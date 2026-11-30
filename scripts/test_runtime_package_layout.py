"""检查七个运行时的职责目录；只要求已有能力，不创建空包凑齐结构。"""
import re
import unittest
from pathlib import Path

RUNTIME = Path(__file__).resolve().parents[1] / "ddd4j-runtime"
FRAMEWORKS = ("guice", "spring", "quarkus", "micronaut", "helidon", "vertx", "dropwizard")
ROLES = ("command", "event", "i18n", "subject", "projection", "scheduler")
REPOSITORY_FRAMEWORKS = ("guice", "spring", "quarkus")


class RuntimePackageLayoutTest(unittest.TestCase):
    def test_role_packages_contain_implementations(self):
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            roles = ROLES + (("repository",) if framework in REPOSITORY_FRAMEWORKS else ())
            for role in roles:
                with self.subTest(framework=framework, role=role):
                    self.assertTrue(any((root / role).rglob("*.java")), root / role)

    def test_runtime_adapters_reside_with_their_responsibility(self):
        roles = {
            "command": r".*CommandBus",
            "event": r".*(EventPublisher|EventHandlerRegistry|EventMessageCodec)",
            "i18n": r".*I18n(Providers?|Factory|Registration|Helper)",
            "subject": r".*Subject(Providers?|Factory|Registration)",
            "projection": r".*(ViewManager|ProjectionRunner|ProjectionMetrics|ProjectionService|ProjectionFactory)",
            "repository": r".*(ProjectionPosition|PositionRepository|PositionDataRepository)",
            "scheduler": r".*(Scheduler|ScheduleHandle)|Runnable(Job|Holder)",
            "health": r".*ReadinessHealth(Check|Indicator)",
        }
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            for path in root.rglob("*.java"):
                for role, pattern in roles.items():
                    if re.fullmatch(pattern, path.stem):
                        with self.subTest(source=path):
                            self.assertEqual(role, path.relative_to(root).parts[0])

    def test_role_packages_do_not_contain_empty_directories(self):
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            for role in (*ROLES, "repository", "health"):
                directory = root / role
                if directory.exists():
                    with self.subTest(directory=directory):
                        self.assertTrue(any(directory.rglob("*.java")), directory)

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
