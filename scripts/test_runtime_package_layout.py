"""检查三个运行时的实际源码目录，包括 Git 不跟踪的空包。"""
import re
import unittest
from pathlib import Path

RUNTIME = Path(__file__).resolve().parents[1] / "ddd4j-runtime"
FRAMEWORKS = ("guice", "spring", "quarkus")
ROLES = ("command", "event", "projection", "repository", "scheduler")


class RuntimePackageLayoutTest(unittest.TestCase):
    def test_role_packages_contain_implementations(self):
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            for role in ROLES:
                with self.subTest(framework=framework, role=role):
                    self.assertTrue(any((root / role).rglob("*.java")), root / role)

    def test_runtime_adapters_reside_with_their_responsibility(self):
        roles = {
            "command": r".*CommandBus",
            "event": r".*(EventPublisher|EventHandlerRegistry)",
            "projection": r".*(ViewManager|ProjectionRunner|ProjectionMetrics|ProjectionService)",
            "repository": r".*(ProjectionPosition|PositionRepository|PositionDataRepository)",
            "scheduler": r".*(Scheduler|ScheduleHandle)|Runnable(Job|Holder)",
        }
        for framework in FRAMEWORKS:
            root = RUNTIME / f"ddd4j-runtime-{framework}" / "src/main/java/io/ddd4j" / framework
            for path in root.rglob("*.java"):
                for role, pattern in roles.items():
                    if re.fullmatch(pattern, path.stem):
                        with self.subTest(source=path):
                            self.assertEqual(role, path.relative_to(root).parts[0])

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
