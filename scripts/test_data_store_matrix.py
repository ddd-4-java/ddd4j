"""验证业务、事件、消息存储可独立选用同一组五种技术。"""
from pathlib import Path
import runpy
from tempfile import TemporaryDirectory
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'ddd4j-data'
TECH = {'jpa', 'mybatis', 'mybatisplus', 'panache', 'r2dbc'}


class DataStoreMatrixTest(unittest.TestCase):
    def test_modules_and_published_coordinates_match(self):
        project = ET.parse(DATA / 'pom.xml')
        model = project.findtext('./{*}modelVersion')
        self.assertIn(model, ('4.0.0', '4.1.0'))
        path = './{*}subprojects/{*}subproject' if model == '4.1.0' else './{*}modules/{*}module'
        modules = [item.text for item in project.findall(path)]
        bom = [item.text for item in ET.parse(ROOT / 'ddd4j-bom/pom.xml').findall(
            './{*}dependencyManagement/{*}dependencies/{*}dependency/{*}artifactId')]
        for prefix in ['ddd4j-data-event-store-', 'ddd4j-data-mq-store-']:
            expected = sorted(prefix + name for name in TECH)
            for entries in [modules, bom, [p.parent.name for p in DATA.glob(prefix + '*/pom.xml')]]:
                self.assertEqual(expected, sorted(name for name in entries if name.startswith(prefix)))
            for name in expected:
                pom = ET.parse(DATA / name / 'pom.xml')
                self.assertEqual(name, pom.findtext('./{*}artifactId'))
        for tech in TECH:
            name = 'ddd4j-data-' + tech
            self.assertIn(name, modules)
            self.assertIn(name, bom)
            for dep in ET.parse(DATA / name / 'pom.xml').findall('./{*}dependencies/{*}dependency'):
                if dep.findtext('{*}scope') != 'test':
                    self.assertNotIn('-store-', dep.findtext('{*}artifactId'))

    def test_stores_compile_against_their_own_foundation(self):
        for tech in TECH:
            for family in ('event', 'mq'):
                name = f'ddd4j-data-{family}-store-{tech}'
                pom = ET.parse(DATA / name / 'pom.xml')
                required = {dep.findtext('{*}artifactId')
                            for dep in pom.findall('./{*}dependencies/{*}dependency')
                            if dep.findtext('{*}groupId') == 'io.ddd4j'
                            and dep.findtext('{*}scope', 'compile') == 'compile'
                            and dep.findtext('{*}optional', 'false') == 'false'}
                with self.subTest(module=name):
                    self.assertIn(f'ddd4j-data-{tech}', required)

    def test_jpa_events_and_projections_share_one_package_tree(self):
        sources = DATA / 'ddd4j-data-event-store-jpa/src'
        for kind, required in {
            'main': ('JpaEventStore', 'JpaProjectionCommitter', 'entity/StoredEventEntity',
                     'entity/ProjectionPositionEntity', 'repository/impl/JpaStoredEventRepositoryImpl',
                     'repository/impl/EntityManagerProjectionPositionRepository'),
            'test': ('JpaProjectionCommitterTest', 'JpaProjectionCommitterPostgresIT',
                     'EntityManagerProjectionPositionRepositoryTest', 'arch/ProjectionJpaModuleIndependenceTest'),
        }.items():
            java = sources / kind / 'java'
            package = java / 'io/ddd4j/data/event/store/jpa'
            for name in required:
                path = package / (name + '.java')
                self.assertTrue(path.is_file(), path)
            for path in (java / 'io/ddd4j/data').rglob('*.java'):
                self.assertIn(package, path.parents, path)
                expected = '.'.join(path.parent.relative_to(java).parts)
                self.assertIn(f'package {expected};', path.read_text().splitlines(), path)

    def test_jpa_event_storage_has_no_retired_classes_or_runtime_mq_dependency(self):
        for module in ("ddd4j-data-jpa", "ddd4j-data-event-store-jpa"):
            main = DATA / module / "src/main/java"
            for retired in ("JpaStore", "JpaProjectionPositionStore", "JpaTransactions"):
                self.assertEqual([], list(main.rglob(retired + ".java")))
        pom = ET.parse(DATA / "ddd4j-data-event-store-jpa/pom.xml")
        scopes = [dep.findtext("{*}scope") for dep in pom.findall("./{*}dependencies/{*}dependency")
                  if dep.findtext("{*}groupId") == "io.ddd4j"
                  and dep.findtext("{*}artifactId") == "ddd4j-data-mq-store-jpa"]
        self.assertEqual(["test"], scopes)

    def test_event_report_gate_rejects_skipped_or_missing_shared_table_coverage(self):
        gate = runpy.run_path(str(ROOT / "scripts/verify-jpa-repository-reports.py"))
        shared = "event.store.panache.SharedEventTableTest"
        self.assertIn("fiveAdaptersContinueOneStreamWithoutCrossingTenants", gate["REQUIRED"][shared])
        with TemporaryDirectory() as tmp:
            base = Path(tmp)
            reports = {}
            for suffix, methods in gate["REQUIRED"].items():
                framework = suffix.split(".")[-2]
                directory = base / f"ddd4j-data-event-store-{framework}/target/surefire-reports"
                directory.mkdir(parents=True, exist_ok=True)
                name = "io.ddd4j.data." + suffix
                suite = ET.Element("testsuite", name=name, tests=str(len(methods)),
                                   failures="0", errors="0", skipped="0")
                for method in methods:
                    ET.SubElement(suite, "testcase", name=method, classname=name)
                reports[suffix] = directory / f"TEST-{name}.xml"
                ET.ElementTree(suite).write(reports[suffix])
            gate["verify"](base)
            report = reports[shared]
            tree = ET.parse(report)
            ET.SubElement(tree.find("testcase"), "skipped")
            tree.write(report)
            with self.assertRaisesRegex(SystemExit, "SharedEventTableTest"):
                gate["verify"](base)
            report.unlink()
            with self.assertRaisesRegex(SystemExit, "SharedEventTableTest"):
                gate["verify"](base)
