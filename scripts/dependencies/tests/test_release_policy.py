"""Regression tests for the three release lines' dependency policy."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / 'scripts'))
from dependencies import scan_vulnerabilities as gate
from dependencies.check_dependencies import resolve_policy
from create_managed_bom_sbom import create_sbom


class ReleaseGateTest(unittest.TestCase):
    def test_policy_and_threshold_cannot_weaken_build_line(self):
        policy = json.loads((ROOT / '.github/dependency-policy.json').read_text())
        for line, threshold in [('1.0.x', 7), ('2.0.x', 7), ('3.0.x', 0)]:
            self.assertEqual(resolve_policy(policy, 'feature/' + line)['cvss_threshold'], threshold)
            self.assertEqual(gate.release_policy(line, 10, line + '.20260630-SNAPSHOT'), (line, threshold))
            self.assertEqual(gate.release_policy('v' + line, 10, line + '.20260630'), (line, threshold))
        with self.assertRaises(ValueError):
            gate.release_policy('feature/2.0.x', 7, '3.0.x.20260630-SNAPSHOT')
        self.assertEqual(gate.release_policy('feature/1.0.x', 4, '1.0.x.20260630')[1], 4)
        for value in (float('nan'), float('inf'), -1):
            with self.assertRaises(ValueError):
                gate.release_policy('feature/2.0.x', value, '2.0.x.20260630')

    def test_every_severity_blocks_either_inventory_on_java21(self):
        with tempfile.TemporaryDirectory() as tmp:
            report = Path(tmp) / 'report.json'
            for item in ({'Severity': 'LOW'}, {'Severity': 'MEDIUM'}, {'Severity': 'UNKNOWN'},
                         {'CVSS': {'nvd': {'V3Score': 0}}}, {'Severity': 'HIGH'}):
                report.write_text(json.dumps({'Results': [{'Vulnerabilities': [item]}]}))
                self.assertEqual(1, gate.count_findings(report, 0))
            for bad in ([], {}, 'broken'):
                report.write_text(json.dumps({'Results': [{'Vulnerabilities': bad}] if bad else bad}))
                with self.assertRaises(ValueError):
                    gate.count_findings(report, 0)

    def test_effective_and_direct_dependencies_are_a_union(self):
        with tempfile.TemporaryDirectory() as tmp:
            p, effective = (Path(tmp) / name for name in ('pom.xml', 'effective.xml'))
            template = ('<project><dependencyManagement><dependencies><dependency><groupId>g</groupId>'
                        '<artifactId>{}</artifactId><version>1</version></dependency></dependencies>'
                        '</dependencyManagement></project>')
            p.write_text(template.format('direct'))
            effective.write_text(template.format('from-import'))
            data = create_sbom(p, '3.0.x', effective)
            self.assertEqual({'direct', 'from-import'}, {c['name'] for c in data['components']})
            effective.write_text('<project/>')
            with self.assertRaises(ValueError):
                create_sbom(p, '3.0.x', effective)

    def test_legacy_review_is_exact_and_cannot_waive_high_scores(self):
        with tempfile.TemporaryDirectory() as tmp:
            inventory, report = (Path(tmp) / f for f in ('review.tsv', 'report.json'))
            inventory.write_text('line\tcoordinate\tversion\tadvisory\tscope\treason\treview\n'
                                 '1.0.x\tg:a\t1\tCVE-1\tmanaged\tJDK\tupstream\n')
            row = {'PkgName': 'g:a', 'InstalledVersion': '1', 'VulnerabilityID': 'CVE-1', 'Severity': 'HIGH'}
            report.write_text(json.dumps({'Results': [{'Vulnerabilities': [row]}]}))
            def missing(line='1.0.x', scope='managed'):
                return gate.review_legacy_findings(inventory, line, [(scope, report)])
            self.assertEqual(missing(), 0)
            self.assertEqual(gate.count_findings(report, 7), 1)
            self.assertEqual(missing(scope='reactor'), 1)
            self.assertEqual(missing(line='2.0.x'), 1)
            row['InstalledVersion'] = '2'
            report.write_text(json.dumps({'Results': [{'Vulnerabilities': [row]}]}))
            self.assertEqual(missing(), 1)

    def test_publication_accepts_only_exact_compatibility_reviews(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            inventory = out / 'review.tsv'
            header = 'line\tcoordinate\tversion\tadvisory\tscope\tseverity\tupstream_fix\treason\treview\n'
            entry = '1.0.x\tg:a\t1\tCVE-1\tmanaged\tHIGH\t2\trequires JDK 17\tcheck backport\n'
            inventory.write_text(header + entry)
            row = dict(PkgName='g:a', InstalledVersion='1', VulnerabilityID='CVE-1',
                       Severity='HIGH', FixedVersion='2')
            reports = [('reactor', out / 'trivy.json'), ('managed', out / 'managed-bom-trivy.json')]

            def check(line='1.0.x', publication=True, scope='managed', **changes):
                for name, path in reports:
                    rows = [dict(row, **changes)] if scope == name else []
                    path.write_text(json.dumps({'Results': [{'Vulnerabilities': rows}]}))
                return gate.evaluate_reports(inventory, line, reports, 7, publication)

            self.assertEqual(0, check())
            self.assertEqual(1, gate.count_findings(reports[1][1], 7))
            self.assertEqual(1, check(publication=False))
            self.assertEqual(1, check(line='2.0.x'))
            self.assertEqual(1, check(scope='reactor'))
            for change in (dict(PkgName='g:b'), dict(InstalledVersion='2'), dict(VulnerabilityID='CVE-2'),
                           dict(Severity='CRITICAL'), dict(Severity='UNKNOWN'), dict(FixedVersion='2, 3')):
                with self.subTest(change=change):
                    self.assertEqual(1, check(**change))
            inventory.write_text(header + entry.replace('1.0.x', '2.0.x'))
            self.assertEqual(0, check(line='2.0.x'))
            inventory.write_text(header + entry.replace('1.0.x', '3.0.x'))
            self.assertEqual(1, check(line='3.0.x', Severity='LOW'))
            for invalid in (entry * 2, entry.replace('requires JDK 17', ''), entry.replace('check backport', '')):
                inventory.write_text(header + invalid)
                with self.assertRaises(ValueError):
                    check()

    def test_required_ci_entry_points(self):
        workflows = ROOT / '.github/workflows'
        for name in ('verify', 'release-candidate', 'deploy'):
            workflow = (workflows / (name + '.yml')).read_text()
            self.assertIn("DDD4J_ENABLE_CVE_SCAN: 'true'", workflow)
            self.assertIn('run: ./scripts/scan-cve.sh', workflow)
            self.assertEqual(name == 'deploy', 'run: ./scripts/scan-cve.sh --publication' in workflow)
            if name == 'deploy':
                self.assertLess(workflow.index('run: ./scripts/scan-cve.sh'), workflow.index('- name: Deploy to Aliyun\n'))
            if name == 'verify':
                self.assertIn('github.base_ref || github.ref_name', workflow)
