"""NVD 配置回归测试。所有样例都使用运行时生成的假值。"""
import contextlib
import io
from pathlib import Path
import tempfile
import unittest

import check_nvd_config as guard


NAMES = dict(variable='nvdApiKeyEnvironmentVariable', xml_key='nvdApiKey',
             env_key='NVD_API_KEY', property_key='nvd.api.key')


class NvdConfigTest(unittest.TestCase):
    def test_reject_inline_keys_without_logging_values(self):
        fake = 'synthetic-' + 'x' * 32
        for template in ('<{xml_key}>\n{}\n</{xml_key}>', 'export {env_key}="{}"',
                         '{env_key}: |\n  {}', '-D{xml_key}={}', '"{property_key}": "{}"',
                         '<{variable}>{}</{variable}>',
                         '{xml_key}: ${{ env.{env_key} }}', '{env_key}: ${{ secrets.OTHER }}'):
            with self.subTest(template=template), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp) / 'config.xml'
                path.write_text(template.format(fake, **NAMES), encoding='utf-8')
                log = io.StringIO()
                with contextlib.redirect_stdout(log), contextlib.redirect_stderr(log):
                    self.assertEqual(1, guard.check([path]))
                self.assertNotIn(fake, log.getvalue())

    def test_only_named_environment_and_org_secret(self):
        for value in ('<{variable}>{env_key}</{variable}>',
                      '{env_key}: ${{{{ secrets.{env_key} }}}}',
                      '-D{variable}={env_key}', 'echo "{env_key} is required"'):
            self.assertFalse(list(guard.violations(value.format(**NAMES))))
