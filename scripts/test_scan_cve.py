"""离线检查依赖扫描报告路径、阈值和错误传播。"""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class ScanCveTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.report = self.root / 'release reports/cve/dependency-check-report.json'
        scripts = self.root / 'scripts'
        scripts.mkdir()
        for name in ('scan-cve.sh', 'dependencies/check_dependencies.py'):
            (scripts / name).parent.mkdir(exist_ok=True)
            shutil.copyfile(Path(__file__).parent / name, scripts / name)
        wrapper = self.root / 'mvnw'
        wrapper.write_text("""#!/usr/bin/env bash
set -eu
[[ "$*" == *"-DfailBuildOnCVSS=7"* ]] || exit 41
for arg in "$@"; do
    if [[ "$arg" == -Dodc.outputDirectory=* ]]; then
        printf '%s' "$REPORT" > "${arg#*=}/dependency-check-report.json"
    fi
done
exit "$STATUS"
""")
        wrapper.chmod(0o755)

    def scan(self, report, status=0):
        env = {'PATH': os.environ['PATH'], 'DDD4J_REPORT_DIR': str(self.report.parents[1]),
               'DDD4J_ENABLE_CVE_SCAN': 'true', 'NVD_API_KEY': self.id(),
               'REPORT': report, 'STATUS': str(status)}
        return subprocess.run(['bash', 'scripts/scan-cve.sh'], cwd=self.root,
                              env=env, capture_output=True).returncode

    def test_keep_report_and_propagate_scanner_failure(self):
        content = '{"dependencies":[{"fileName":"fixture.jar"}]}'
        self.assertEqual(19, self.scan(content, 19))
        self.assertEqual(content, self.report.read_text())
        self.assertEqual(0, self.scan(content))

    def test_reject_empty_or_invalid_inventory(self):
        for content in ('', '{}', '{"dependencies":[]}', 'not JSON'):
            with self.subTest(content=content):
                self.assertNotEqual(0, self.scan(content))
