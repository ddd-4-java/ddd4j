"""冻结、日常收敛与正式发布的边界回归。"""
import json
import pathlib
import tempfile
import unittest
from unittest.mock import patch
import urllib.error

import bootstrap_dependency_catalog as catalog
import three_line_ci as ci

ROOT = pathlib.Path(__file__).resolve().parents[1]


class BoundaryTest(unittest.TestCase):
    def test_cloud_only_in_daily(self):
        with tempfile.TemporaryDirectory() as folder:
            stage = pathlib.Path(folder)
            roots = [stage / str(i) for i in range(3)]
            lines = {v: dict(status='pending', reason='cloud') for _, v in ci.GATE.EXPECTED}
            cloud = dict(id='BROKER-ADAPTERS', gate='cloud-broker', lines=lines)
            def run(rows, daily=True):
                payload = json.dumps(dict(schemaVersion=1, scenarios=rows)).encode()
                for root in roots:
                    path = root / 'verification/three-line-parity/scenario-matrix.json'
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_bytes(payload)
                return ci.GATE.scenario_matrix(stage, roots, payload, daily=daily)
            self.assertEqual('BLOCKED', run([cloud], False)['status'])
            report = run([cloud])
            self.assertEqual('PASS', report['status'])
            self.assertEqual(3, len(report['releasePending']))
            self.assertEqual('BLOCKED', run([cloud, dict(id='NEW', lines=lines)])['status'])
            self.assertNotEqual('PASS', run([dict(cloud, id='OTHER')])['status'])
            self.assertNotEqual('PASS', run([dict(cloud, gate='unknown')])['status'])
            self.assertEqual('FAIL', run([cloud, dict(id='BROKEN', lines={})])['status'])

    def test_central_rate_limit_is_bounded(self):
        url = 'https://repo.maven.apache.org/maven2/a.jar'
        with patch.object(catalog.urllib.request, 'build_opener') as opener, patch.object(catalog.OriginBackoff, 'wait') as wait:
            fetch = catalog.downloader([], ROOT / 'absent')
            error = urllib.error.HTTPError(url, 429, 'limited', {'Retry-After': '3'}, None)
            opener.return_value.open.side_effect = error
            with self.assertRaises(urllib.error.HTTPError):
                fetch(url)
            self.assertEqual(4, opener.return_value.open.call_count)
            self.assertEqual(4, wait.call_count)

    def test_release_evidence_is_required(self):
        workflows = ROOT / '.github/workflows'
        cloud = (workflows / 'cloud-broker.yml').read_text()
        self.assertIn('workflow_dispatch:', cloud)
        self.assertNotIn('  push:', cloud)
        for name in ['release-candidate', 'deploy', 'cloud-broker']:
            text = (workflows / (name + '.yml')).read_text()
            self.assertIn('verify-cloud-mq-rc-evidence.sh', text)
            self.assertNotIn('continue-on-error: true', text)
            if name == 'deploy':
                self.assertLess(text.index('verify-cloud-mq-rc-evidence.sh'), text.index('- name: Deploy to Aliyun'))
        for name in ['release-candidate', 'deploy']:
            text = (workflows / (name + '.yml')).read_text()
            self.assertIn('cloud_mq_policy', text)
            self.assertIn('accepted-risk', text)
        rc = (workflows / 'release-candidate.yml').read_text()
        for field in ('cloud_risk_owner', 'cloud_risk_reason', 'cloud_risk_valid_until'):
            self.assertIn(field, rc)
        self.assertIn('ddd4j-cloud-mq-release-waiver', (workflows.parent.parent / 'scripts/verify-cloud-mq-rc-evidence.sh').read_text())
        for name in ['verify', 'deploy', 'release-candidate', 'three-line-convergence']:
            self.assertIn('dependency_baseline.py', (workflows / (name + '.yml')).read_text())

    def test_retry_after_date_and_success_after_429(self):
        url = 'https://repo.maven.apache.org/maven2/demo.jar'
        with patch('time.time', return_value=1):
            self.assertEqual(4, catalog.retry_delay('Thu, 01 Jan 1970 00:00:05 GMT', 1, 1))
        with patch.object(catalog.urllib.request, 'build_opener') as opener, patch.object(catalog.OriginBackoff, 'wait') as wait:
            fetch = catalog.downloader([], ROOT / 'missing')
            response = unittest.mock.MagicMock()
            response.__enter__.return_value.read.return_value = b'payload'
            error = urllib.error.HTTPError(url, 429, 'limited', {}, None)
            opener.return_value.open.side_effect = [error, response]
            self.assertEqual(b'payload', fetch(url))
            self.assertEqual(2, wait.call_count)
            error = urllib.error.HTTPError(url, 429, 'limited', {}, None)
            opener.return_value.open.side_effect = error
            with self.assertRaises(urllib.error.HTTPError):
                fetch(url)
            self.assertEqual(6, wait.call_count)

    def test_cache_uses_pinned_release_and_rejects_corruption(self):
        import hashlib
        import zipfile
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            jar = root / 'demo.jar'
            with zipfile.ZipFile(jar, 'w') as z:
                z.writestr('sample.txt', 'test')
            data = jar.read_bytes()
            sha = hashlib.sha256(data).hexdigest()
            entry = root / sha
            entry.write_bytes(data)
            target = root / 'output.jar'
            self.assertIsNone(catalog.cached_release(root, target, None))
            self.assertEqual(sha, catalog.cached_release(root, target, sha)['sha256'])
            entry.write_bytes(b'corrupt')
            self.assertIsNone(catalog.cached_release(root, target, sha))
            self.assertEqual(data, target.read_bytes())
            with self.assertRaisesRegex(ValueError, 'frozen Central checksum mismatch'):
                catalog.verified_download('https://repo/demo.jar', target, lambda _: data, '0' * 64)
        pins = json.loads((ROOT / 'config/dependencies/central-jars.json').read_text())
        self.assertTrue(all('SNAPSHOT' not in k and not k.startswith('io.github.easy4j:') for k in pins))
        for key in ('org.webjars.bower:stomp-websocket:2.3.4:', 'io.vertx:vertx-service-discovery:4.5.36:tests'):
            self.assertRegex(pins[key], r'^[0-9a-f]{64}$')

    def test_evidence_must_match_candidate_and_workflow(self):
        from check_evidence_run import validate
        repo = 'org/sample'
        sha = 'a' * 40
        run = dict(repository=dict(full_name=repo), head_repository=dict(full_name=repo),
                   path='.github/workflows/cloud-broker.yml', head_sha=sha,
                   status='completed', conclusion='success', event='workflow_dispatch')
        validate(run, repo, sha, 'cloud-broker')
        for key, value in [('head_sha', 'b' * 40), ('event', 'pull_request'), ('conclusion', 'failure'),
                           ('head_repository', dict(full_name='fork/repo')), ('path', 'unrelated')]:
            with self.subTest(key=key), self.assertRaises(ValueError):
                validate({**run, key: value}, repo, sha, 'cloud-broker')
        with self.assertRaises(ValueError):
            validate(run, repo, sha, 'release-candidate')

    def test_dependency_drift_is_blocked(self):
        import dependency_baseline as baseline
        baseline.check(ROOT)
        with patch.object(baseline, 'inputs', return_value={'pom.xml': 'changed'}):
            with self.assertRaisesRegex(ValueError, 'dependency inputs changed'):
                baseline.check(ROOT)
