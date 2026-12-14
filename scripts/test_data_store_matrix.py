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
    def test_storage_repositories_inherit_their_framework(self):
        for tech, prefix, base in (("mybatis", "Mybatis", "Mybatis"),
                                   ("mybatisplus", "MybatisPlus", "Mybatis"),
                                   ("panache", "Panache", "Panache"),
                                   ("r2dbc", "R2dbc", "R2dbc")):
            foundation = DATA / f"ddd4j-data-{tech}/src/main/java/io/ddd4j/data/{tech}/repository"
            contract = base + "AggregateRepository"
            with self.subTest(tech=tech):
                self.assertIn("public interface " + contract + "<", (foundation / (contract + ".java")).read_text())
                self.assertIn("extends Abstract" + contract + "<",
                              (foundation / "impl/BaseRepositoryImpl.java").read_text())
            for family, record in (("event", "StoredEvent"), ("mq", "InboxRecord"), ("mq", "OutboxRecord")):
                repo = DATA / (f"ddd4j-data-{family}-store-{tech}/src/main/java/"
                               f"io/ddd4j/data/{family}/store/{tech}/repository")
                name = prefix + record + "Repository"
                with self.subTest(repository=name):
                    interface = repo / (name + ".java")
                    implementation = repo / "impl" / (name + "Impl.java")
                    self.assertTrue(interface.is_file(), interface)
                    self.assertIn("extends " + contract + "<", " ".join(interface.read_text().split()))
                    impl = " ".join(implementation.read_text().split())
                    self.assertIn("extends BaseRepositoryImpl<", impl)
                    self.assertIn("implements " + name, impl)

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

    def test_events_and_messages_use_their_own_package_roots(self):
        for tech in sorted(TECH):
            for family in ('event', 'mq'):
                sources = DATA / f'ddd4j-data-{family}-store-{tech}/src'
                for kind in ('main', 'test'):
                    java = sources / kind / 'java'
                    package = java / f'io/ddd4j/data/{family}/store/{tech}'
                    with self.subTest(module=sources.parent.name, kind=kind):
                        files = list((java / 'io/ddd4j/data').rglob('*.java'))
                        self.assertTrue(files, java)
                        for path in files:
                            self.assertIn(package, path.parents, path)
                            expected = '.'.join(path.parent.relative_to(java).parts)
                            self.assertIn(f'package {expected};', path.read_text().splitlines(), path)
                            if kind == 'main':
                                if path.stem.endswith('Entity'):
                                    self.assertEqual(package / 'entity', path.parent, path)
                                elif path.stem.endswith(('RepositoryImpl', 'ProjectionPositionRepository')):
                                    self.assertEqual(package / 'repository/impl', path.parent, path)
                                elif path.stem.endswith(('EventStore', 'InboxStore', 'OutboxStore', 'Committer')):
                                    self.assertEqual(package, path.parent, path)

    def test_mq_repository_implementations_and_mybatis_xml_are_wired(self):
        for tech, prefix in (("jpa", "Jpa"), ("mybatis", "Mybatis"), ("r2dbc", "R2dbc")):
            module = DATA / f"ddd4j-data-mq-store-{tech}/src/main"
            package = Path(f"io/ddd4j/data/mq/store/{tech}")
            for box in ("Inbox", "Outbox"):
                with self.subTest(tech=tech, box=box):
                    contract = f"{prefix}{box}RecordRepository"
                    repo = module / "java" / package / "repository"
                    self.assertTrue((repo / (contract + ".java")).is_file())
                    self.assertTrue((repo / "impl" / (contract + "Impl.java")).is_file())
                    if tech == "mybatis":
                        mapper = f"{box}RecordMapper"
                        xml = module / "resources" / package / "mapper" / (mapper + ".xml")
                        self.assertEqual(".".join((*package.parts, "mapper", mapper)),
                                         ET.parse(xml).getroot().get("namespace"))

    def test_no_generic_store_parents_or_nested_mapper_rows(self):
        for tech, retired in [('mybatis', 'MybatisStore'), ('r2dbc', 'R2dbcStore')]:
            main = DATA / f'ddd4j-data-{tech}/src/main/java'
            self.assertEqual([], list(main.rglob(retired + '.java')))
        for family, entity in [('event', 'StoredEventEntity'), ('mq', 'OutboxRecordEntity')]:
            folder = DATA / f'ddd4j-data-{family}-store-mybatis/src/main/java/io/ddd4j/data/{family}/store/mybatis'
            self.assertTrue((folder / f'entity/{entity}.java').is_file())
            for mapper in (folder / 'mapper').glob('*.java'):
                self.assertNotIn('class Row ', mapper.read_text())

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

    def test_bytecode_gate_rejects_bypasses_and_unused_interfaces(self):
        gate = runpy.run_path(str(ROOT / "scripts/verify-data-store-foundations.py"))
        entry = "event/store/r2dbc/R2dbcAsyncEventStore"
        method = "io/ddd4j/data/event/store/r2dbc/repository/R2dbcStoredEventRepository.insertData"
        dispatch = f"  8: invokeinterface #8, 3 // InterfaceMethod {method}:()V"
        verify = gate["verify_dispatch"]
        verify(entry, dispatch, {method})
        with self.assertRaisesRegex(SystemExit, "insertData"):
            verify(entry, f"#8 = InterfaceMethodref #1.#2 // {method}:()V", {method})
        direct = "  14: invokeinterface #9, 2 // InterfaceMethod io/r2dbc/spi/Connection.createStatement:()V"
        with self.assertRaisesRegex(SystemExit, "createStatement"):
            verify(entry, dispatch + "\n" + direct, {method})
        for namespace in ("javax", "jakarta"):
            bypass = f"  19: invokeinterface #10, 2 // InterfaceMethod {namespace}/persistence/EntityManager.persist:()V"
            with self.subTest(namespace=namespace), self.assertRaisesRegex(SystemExit, "persist"):
                verify(entry, dispatch + "\n" + bypass, {method})

    def test_method_references_require_a_bootstrap_method_argument(self):
        gate = runpy.run_path(str(ROOT / "scripts/verify-data-store-foundations.py"))
        method = "javax/persistence/EntityManager.remove"
        for opcode in ("invokeinterface", "REF_invokeInterface"):
            with self.subTest(opcode=opcode):
                handle = f"      #164 {opcode} {method}:(Ljava/lang/Object;)V"
                self.assertNotIn(method, gate["invocations"](handle))
                bootstrap = "BootstrapMethods:\n" + handle
                self.assertIn(method, gate["invocations"](bootstrap, interfaces_only=True))
                self.assertIn(method, gate["invocations"](bootstrap))

    def test_compiled_repository_gate_rejects_indirect_bases_and_incorrect_types(self):
        gate = runpy.run_path(str(ROOT / "scripts/verify-data-store-foundations.py"))
        verify = gate["require_inheritance"]
        types = "Invoice, InvoiceRow, InvoiceQuery, java.lang.Long"
        expected = ("db.AggregateRepository", "db.BaseRepositoryImpl", types, "db.Events", "db.EventsImpl")
        contract = f"public interface db.Events extends db.AggregateRepository<{types}>"
        implementation = f"public final class db.EventsImpl extends db.BaseRepositoryImpl<{types}> implements db.Events"
        verify(contract, implementation, *expected)
        for incorrect in ("other.BaseRepositoryImpl", "db.Wrapper"):
            with self.assertRaisesRegex(SystemExit, "直接父类"):
                verify(contract, implementation.replace("db.BaseRepositoryImpl", incorrect), *expected)
        with self.assertRaisesRegex(SystemExit, "直接父接口"):
            verify(contract.replace("java.lang.Long", "java.lang.String"), implementation, *expected)
        with self.assertRaisesRegex(SystemExit, "直接父类"):
            verify(contract, implementation.replace("InvoiceRow", "OtherRow"), *expected)

    def test_event_report_gate_rejects_skipped_or_missing_shared_table_coverage(self):
        gate = runpy.run_path(str(ROOT / "scripts/verify-jpa-repository-reports.py"))
        shared = "event.store.panache.SharedEventTableTest"
        self.assertIn("fiveAdaptersContinueOneStreamWithoutCrossingTenants", gate["REQUIRED"][shared])
        mq = "mq.store.panache.PanacheMQStoreTest"
        self.assertIn("expiredLeaseCannotOverwriteNewOwnerAfterOuterRollback", gate["REQUIRED"][mq])
        self.assertEqual(TECH, {k.split(".")[2] for k in gate["REQUIRED"] if k.startswith("mq.")})
        with TemporaryDirectory() as tmp:
            base = Path(tmp)
            reports = {}
            for suffix, methods in gate["REQUIRED"].items():
                family, _, framework, _ = suffix.split(".")
                directory = base / f"ddd4j-data-{family}-store-{framework}/target/surefire-reports"
                directory.mkdir(parents=True, exist_ok=True)
                name = "io.ddd4j.data." + suffix
                suite = ET.Element("testsuite", name=name, tests=str(len(methods)),
                                   failures="0", errors="0", skipped="0")
                for method in methods:
                    ET.SubElement(suite, "testcase", name=method, classname=name)
                reports[suffix] = directory / f"TEST-{name}.xml"
                ET.ElementTree(suite).write(reports[suffix])
            gate["verify"](base)
            original = reports[mq].read_bytes()
            reports[mq].unlink()
            with self.assertRaisesRegex(SystemExit, "PanacheMQStoreTest"):
                gate["verify"](base)
            reports[mq].write_bytes(original)
            report = reports[shared]
            tree = ET.parse(report)
            ET.SubElement(tree.find("testcase"), "skipped")
            tree.write(report)
            with self.assertRaisesRegex(SystemExit, "SharedEventTableTest"):
                gate["verify"](base)
            report.unlink()
            with self.assertRaisesRegex(SystemExit, "SharedEventTableTest"):
                gate["verify"](base)
