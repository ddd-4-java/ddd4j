"""从仓库外调用与开发者相同的生成命令，验证新项目和门禁的失败路径。"""
import importlib.util
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
CREATE = ROOT / "scripts/create-project.py"


class ProjectTemplateTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.work = Path(directory.name)
        self.project = self.work / "new service"

    def generate(self, *args, success=True):
        result = subprocess.run(
            [sys.executable, str(CREATE), str(self.project), "--group-id", "dev.team",
             "--artifact-id", "dispatch-config", *args], cwd=self.work,
            text=True, capture_output=True)
        self.assertEqual(success, result.returncode == 0, result.stdout + result.stderr)
        return result

    def test_generation_outside_checkout(self):
        self.generate("--package", "dev.team.dispatch")
        for path in ("AGENTS.md", "README.md", "pom.xml", ".github/workflows/verify.yml",
                     ".github/PULL_REQUEST_TEMPLATE.md", ".mvn/wrapper/maven-wrapper.properties",
                     "mvnw", "mvnw.cmd", "scripts/verify.py",
                     "src/main/java/dev/team/dispatch/domain/model/Config.java",
                     "src/test/java/dev/team/dispatch/ConfigContractTest.java"):
            self.assertTrue((self.project / path).is_file(), path)
        pom = (self.project / "pom.xml").read_text()
        self.assertIn("<artifactId>dispatch-config</artifactId>", pom)
        self.assertIn("ddd4j-bom", pom)
        self.assertNotIn("ddd4j-sample-", pom)
        guide = (self.project / "AGENTS.md").read_text()
        rules = r"^\| (DDD4J-\d\d|R\d\d) \| ([^|]+) \|"
        source = re.findall(rules, (ROOT / "AGENTS.md").read_text(), re.M)
        self.assertEqual(18, len(source))
        self.assertEqual(source, re.findall(rules, guide, re.M))
        self.assertNotIn("ddd4j-samples/", guide)
        self.assertNotIn(str(ROOT), guide)
        self.assertIn("adapter.web", guide)
        self.assertIn("start", guide)
        test = (self.project / "src/test/java/dev/team/dispatch/ArchitectureTest.java").read_text()
        for package in ("adapter", "start", "bootstrap"):
            self.assertIn(f'"dev.team.dispatch.{package}.."', test)
        self.assertIn("python3 scripts/verify.py", (self.project / ".github/workflows/verify.yml").read_text())
        self.assertTrue((self.project / "mvnw").stat().st_mode & 0o111)

    def test_invalid_input_never_writes(self):
        revision = re.search(r"<revision>([^<]+)</revision>",
                             (ROOT / "pom.xml").read_text(encoding="utf-8")).group(1)
        other = ("1.0.x." if revision.startswith("3.0.x.") else "3.0.x.") + revision.split(".", 3)[3]
        for flag, value in (("--package", "x.while"), ("--package", "com..demo"),
                            ("--group-id", "com/../../bad"), ("--artifact-id", "../other"),
                            ("--ddd4j-version", other)):
            with self.subTest(value=value):
                self.generate(flag, value, success=False)
                self.assertEqual([], list(self.work.iterdir()))

    def test_collision_preserves_user_work(self):
        self.project.mkdir()
        (self.project / "AGENTS.md").write_text("my rules")
        self.generate(success=False)
        self.assertEqual("my rules", (self.project / "AGENTS.md").read_text())
        self.assertEqual(1, len(list(self.project.iterdir())))

    def test_framework_ci_verifies_a_real_consumer_after_install(self):
        flow = (ROOT / ".github/workflows/verify.yml").read_text()
        self.assertIn("scripts/test_project_template.py", flow)
        coverage = flow.split("\n  coverage-gate:", 1)[1].split("\n  supply-chain-reports:", 1)[0]
        self.assertLess(coverage.index("-DskipTests install"), coverage.index("scripts/create-project.py"))
        step = coverage.split("scripts/create-project.py", 1)[1].split("- name:", 1)[0]
        self.assertIn("python3 scripts/verify.py", step)
        self.assertNotIn("|| true", step)

    def test_required_cases_cannot_be_replaced_by_passing_neighbors(self):
        self.generate()
        spec = importlib.util.spec_from_file_location("generated", self.project / "scripts/verify.py")
        gate = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(gate)
        methods = set().union(*gate.REQUIRED.values())
        self.assertTrue({"inheritedCrudAndAudit", "declaredFilterAndStrictCardinality",
                         "aggregateRejectsBlankValueAndIgnoresRetry", "scopedRegistryRestoresOuterSession",
                         "fillsOnlyRequestedPageInOneBatch", "rollbackAndTenantIsolation",
                         "domainStaysIndependentOfHostAndData"}.issubset(methods))

    def test_generated_checks_reject_missing_rules_and_invalid_evidence(self):
        self.generate()
        spec = importlib.util.spec_from_file_location("generated", self.project / "scripts/verify.py")
        gate = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(gate)
        gate.check_project()
        guide = self.project / "AGENTS.md"
        original = guide.read_text()
        for key in ("DDD4J-07", "R09", "R10"):
            guide.write_text(original.replace(key, "omitted"))
            with self.assertRaisesRegex(ValueError, key):
                gate.check_project()
        guide.write_text(original)
        review = self.project / ".github/PULL_REQUEST_TEMPLATE.md"
        template = review.read_text()
        for key, question in re.findall(r"^\| (R\d\d) \| ([^|]+) \|", original, re.M):
            self.assertIn(f"{key} {question}", template)
            review.write_text(template.replace(f"{key} {question}", f"{key} 仅核对编号"))
            with self.assertRaisesRegex(ValueError, key):
                gate.check_project()
            review.write_text(template)
        with self.assertRaises(ValueError):
            gate.check_reports()
        reports = self.project / "target/surefire-reports"
        reports.mkdir(parents=True)
        for name, tests in gate.REQUIRED.items():
            cases = "".join(f'<testcase classname="{name}" name="{test}"/>' for test in tests)
            (reports / f"TEST-{name}.xml").write_text(
                f'<testsuite name="{name}" tests="{len(tests)}" skipped="0" failures="0" errors="0">{cases}</testsuite>')
        gate.check_reports()
        report = next(reports.glob("TEST-*.xml"))
        good = report.read_text()
        for bad in ("<testsuite/>", good.replace('classname="', 'classname="wrong.'),
                    re.sub(r'(<testcase [^>]* name=")[^"]+', r'\1unrelatedTest', good, count=1),
                    good.replace('skipped="0"', 'skipped="1"'),
                    good.replace('name="', 'name="wrong.'),
                    good.replace('/>', '><skipped/></testcase>', 1),
                    good.replace('/>', '><failure/></testcase>', 1),
                    good.replace('/>', '><error/></testcase>', 1)):
            report.write_text(bad)
            with self.assertRaises(ValueError):
                gate.check_reports()
