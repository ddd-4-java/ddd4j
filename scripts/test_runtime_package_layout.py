"""检查七个运行时的职责目录；只要求已有能力，不创建空包凑齐结构。"""
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

RUNTIME = Path(__file__).resolve().parents[1] / "ddd4j-runtime"
JDK17 = "<java.version>17</java.version>" in (RUNTIME.parent / "pom.xml").read_text()
FRAMEWORKS = ("guice", "spring", "quarkus", "micronaut", "helidon", "vertx", "dropwizard")
ROLES = ("command", "event", "i18n", "subject", "projection", "scheduler")
REPOSITORY_FRAMEWORKS = ("guice", "spring", "quarkus")
OPTIONAL_ROLES = {"annotation", "aspect", "config", "context", "extension", "health",
                  "module", "properties", "repository"}
SPECIAL_ROLES = {"spring": {"delivery", "util"}, "dropwizard": {"logging"}}
GUICE_MODULES = {
    "GuiceAnnotationModule", "GuiceDddModule", "GuiceCacheModule", "GuiceCommandModule",
    "GuiceCryptoModule", "GuiceJdbcProjectionModule", "GuiceLogsModule",
    "GuiceMybatisModule", "GuiceProjectionModule", "GuicePropertyLoader",
}
# 只保留已有的入口和兼容类。新增装配实现按职责入包，不能靠类名后缀自动放行。
ROOT_TYPES = {
    "spring": set(),
    "quarkus": {"DddInitializer", "Ddd4jQuarkusRuntime"},
    "guice": {"Ddd4jGuiceRuntime", "GuiceConstants"},
    "micronaut": {"Ddd4jMicronautFactory", "Ddd4jMicronautRuntime"},
    "vertx": {"Ddd4jVertxRuntime"},
    "helidon": {"Ddd4jHelidonConfig", "Ddd4jHelidonRuntime"},
    "dropwizard": {"Ddd4jBundle", "Ddd4jDropwizardRuntime"} | (
        {"Ddd4jLogbackAccessRequestLogFactory", "Ddd4jLogbackAccessRequestLayout"} if JDK17 else set()),
}


def has_implementation(directory):
    return any(path.name != "package-info.java" for path in directory.rglob("*.java"))


class RuntimePackageLayoutTest(unittest.TestCase):
    def test_default_runtime_suite_includes_unit_and_integration_tests(self):
        for framework in FRAMEWORKS:
            with self.subTest(framework=framework):
                project = ET.parse(RUNTIME / f"ddd4j-runtime-{framework}/pom.xml")
                plugins = project.findall("./{*}build/{*}plugins/{*}plugin")
                surefire = [p for p in plugins if p.findtext("{*}artifactId") == "maven-surefire-plugin"]
                self.assertEqual(1, len(surefire))
                patterns = {entry.text for entry in surefire[0].findall(
                    "./{*}configuration/{*}includes/{*}include")}
                self.assertIn("**/*Test.java", patterns)
                self.assertIn("**/*IT.java", patterns)

    def test_role_packages_contain_implementations(self):
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            roles = ROLES + (("repository",) if framework in REPOSITORY_FRAMEWORKS else ())
            for role in roles:
                with self.subTest(framework=framework, role=role):
                    self.assertTrue(has_implementation(root / role), root / role)

    def test_root_entries_and_optional_packages(self):
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}/src/main/java/io/ddd4j" / framework
            allowed = set(ROLES) | OPTIONAL_ROLES | SPECIAL_ROLES.get(framework, set())
            with self.subTest(framework=framework):
                directories = {path.name for path in root.iterdir() if path.is_dir()}
                self.assertFalse(directories - allowed, directories - allowed)
                entries = {path.stem for path in root.glob("*.java") if path.name != "package-info.java"}
                self.assertEqual(ROOT_TYPES[framework], entries)

    def test_framework_wiring_and_compatibility_paths(self):
        # 保留外部入口，同步约束从入口分离出来的真实实现。
        paths = {
            "guice": ("module/GuiceCoreModule",
                      "command/javalin/JavalinCommandBus", "projection/javalin/JavalinProjectionViewManager",
                      "scheduler/javalin/JavalinProjectionScheduler"),
            "helidon": ("extension/Ddd4jHelidonExtension", "extension/HelidonBeanResolver"),
            "micronaut": ("command/MicronautCommandFactory",
                          "event/MicronautEventFactory"),
            "quarkus": ("config/QuarkusProjectionConfig", "projection/QuarkusCqrsProducer"),
            "spring": ("config/SpringCommandConfig", "config/SpringProjectionConfig", "config/MissingBeanCondition",
                       "repository/jpa/JpaProjectionPositionRepository",
                       "repository/legacy/SpringJpaProjectionPositionRepository"),
            "vertx": ("projection/VertxProjectionViewManager",
                      "projection/VertxProjectionFactory"),
            "dropwizard": ("projection/DropwizardProjectionViewManager",
                           "projection/DropwizardProjectionFactory"),
        }
        for framework, entries in paths.items():
            root = RUNTIME / f"ddd4j-runtime-{framework}/src/main/java/io/ddd4j" / framework
            for entry in entries:
                with self.subTest(framework=framework, entry=entry):
                    self.assertTrue((root / (entry + ".java")).is_file())
        namespace = "javax" if "<java.version>1.8</java.version>" in (RUNTIME.parent / "pom.xml").read_text() else "jakarta"
        spi = RUNTIME / f"ddd4j-runtime-helidon/src/main/resources/META-INF/services/{namespace}.enterprise.inject.spi.Extension"
        self.assertEqual(["io.ddd4j.helidon.extension.Ddd4jHelidonExtension"], spi.read_text().splitlines())

    def test_guice_modules_are_in_module_package(self):
        root = RUNTIME / "ddd4j-runtime-guice/src/main/java/io/ddd4j/guice"
        for name in sorted(GUICE_MODULES):
            with self.subTest(module=name):
                implementation = root / "module" / f"{name}.java"
                self.assertTrue(implementation.is_file(), implementation)

        # 类型关系覆盖未以 Module 命名的安装模块和它们的子类。
        declarations = {}
        for path in root.rglob("*.java"):
            source = re.sub(r"/\*.*?\*/|//[^\n]*", "", path.read_text(), flags=re.S)
            header = re.search(r"\b(?:class|interface|enum|record)\s+" + re.escape(path.stem) + r"\b([^{}]*)\{", source)
            if header:
                # 泛型参数的上界不是这个类的父类型。
                inheritance = header[1]
                while re.search(r"<[^<>]*>", inheritance):
                    inheritance = re.sub(r"<[^<>]*>", "", inheritance)
                parents = re.search(r"\b(?:extends|implements)\s+(.+)", inheritance, re.S)
                if parents:
                    declarations[path] = set(re.findall(r"\b[A-Za-z_$][\w$]*\b", parents[1]))
        module_types = {"AbstractModule", "PrivateModule", "Module"}
        while True:
            subclasses = {path.stem for path, parents in declarations.items() if parents & module_types}
            if subclasses <= module_types:
                break
            module_types.update(subclasses)
        for path in declarations:
            if path.stem in module_types:
                self.assertEqual("module", path.relative_to(root).parts[0], path)
                self.assertTrue(path.stem.startswith("Guice"), path)

    def test_helidon_cdi_observers_are_in_extension_package(self):
        root = RUNTIME / "ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon"
        implementation = (root / "extension/Ddd4jHelidonExtension.java").read_text()
        for event in ("AfterBeanDiscovery", "AfterDeploymentValidation", "BeforeShutdown"):
            with self.subTest(event=event):
                self.assertIn(f"@Observes {event}", implementation)

    def test_runtime_adapters_reside_with_their_responsibility(self):
        roles = {
            "command": r".*Command(Bus|Factory)",
            "event": r".*(EventPublisher|EventHandlerRegistry|EventMessageCodec|EventFactory)",
            "i18n": r".*I18n(Providers?|Factory|Registration|Helper)",
            "subject": r".*Subject(Providers?|Factory|Registration)",
            "projection": r".*(ViewManager|ProjectionRunner|ProjectionMetrics|ProjectionService|ProjectionFactory|ProjectionCommitter|CqrsProducer)",
            "repository": r".*(ProjectionPosition|PositionRepository|PositionDataRepository)",
            "scheduler": r".*(Scheduler|ScheduleHandle)|Runnable(Job|Holder)",
            "health": r".*ReadinessHealth(Check|Indicator)",
            "module": r".*Module",
            "extension": r".*Extension",
            "config": r".*Config",
            "properties": r".*(Properties|PropertySourcePostProcessor)",
        }
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            for path in root.rglob("*.java"):
                if path.parent == root and path.stem in ROOT_TYPES[framework]:
                    continue
                # 单一能力的配置跟随所属实现。
                if (framework, path.relative_to(root).as_posix()) in {
                        ("quarkus", "event/Ddd4jEventStoreConfig.java"),
                        ("spring", "delivery/SpringMQDeliveryConfig.java")}:
                    continue
                for role, pattern in roles.items():
                    if re.fullmatch(pattern, path.stem):
                        with self.subTest(source=path):
                            self.assertEqual(role, path.relative_to(root).parts[0])

    def test_role_packages_do_not_contain_empty_directories(self):
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            for directory in root.rglob("*"):
                if directory.is_dir():
                    with self.subTest(directory=directory):
                        self.assertTrue(has_implementation(directory), directory)

    def test_runtime_sources_do_not_reference_retired_packages(self):
        retired = re.compile(r"io\.ddd4j\.(?:" + "|".join(FRAMEWORKS) + r")\.cqrs\b")
        for framework in FRAMEWORKS:
            module = RUNTIME / f"ddd4j-runtime-{framework}"
            for scope in ("main", "test"):
                for path in (module / "src" / scope).rglob("*"):
                    if path.is_file() and path.suffix in (".java", ".xml", ".json", ".properties", ".yml", ".yaml"):
                        with self.subTest(source=path):
                            self.assertIsNone(retired.search(path.read_text()), path)

    def test_sources_and_tests_use_their_declared_paths(self):
        for framework in FRAMEWORKS:
            module = RUNTIME / f"ddd4j-runtime-{framework}"
            for scope in ("main", "test"):
                java = module / "src" / scope / "java"
                root = java / "io/ddd4j"
                with self.subTest(framework=framework, scope=scope):
                    self.assertFalse((root / "data").exists())
                    self.assertFalse((root / framework / "cqrs").exists())
                    for path in root.rglob("*.java"):
                        expected = ".".join(path.parent.relative_to(java).parts)
                        declaration = re.search(r"^package ([\w.]+);", path.read_text(), re.MULTILINE)
                        self.assertIsNotNone(declaration, path)
                        self.assertEqual(expected, declaration[1], path)
                        self.assertEqual(framework, path.relative_to(root).parts[0], path)
