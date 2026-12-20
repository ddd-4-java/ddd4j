"""CI 必须只汇总本次的三份可核验结果，缺失、替换或超时均不能通过。"""
import json
import os
import sys
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

if __package__:
    from . import three_line_ci as ci
else:
    import three_line_ci as ci


class MatrixGateTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.prepared = self.root / "prepared"
        self.prepared.mkdir()
        shas = [str(i) * 40 for i in range(1, 4)]
        self.inputs = [{"sha": sha, "treeFingerprint": str(i) * 64} for i, sha in enumerate(shas)]
        self.report = {
            "runId": "a" * 32, "phase": "prepare", "status": "PREPARED",
            "inputStable": True, "expectedShas": shas,
            "roots": [{"before": source, "after": source, "jdk": {"version": str(major)}}
                      for source, (major, _) in zip(self.inputs, ci.GATE.EXPECTED)],
            "checks": {k: {"status": "PASS"} for k in ci.GATE.VERIFY_CHECKS
                       if k not in ci.LINE_CHECKS and k != "scenario-execution"},
        }
        env = patch.dict(os.environ, GITHUB_OUTPUT=str(self.root / "outputs"))
        env.start()
        self.addCleanup(env.stop)
        self.payloads = {}
        self.seals = {}
        self.seal_prepare()
        for i, (major, version) in enumerate(ci.GATE.EXPECTED):
            self.payloads[major] = {
                "runId": self.report["runId"], "version": version, "prepared": self.digest,
                "input": self.inputs[i], "jdk": {"version": str(major)},
                "checks": {name: {"status": "PASS"} for name in ci.line_checks(major)},
                "scenarios": {"version": version, "status": "PASS", "mappedTests": 1,
                              "uniqueReports": 1, "executedTests": 1, "issues": []},
            }
            self.seal_line(major)

    def seal_prepare(self):
        (self.prepared / "preparation.json").write_text(json.dumps(self.report))
        self.digest = ci.digest(self.prepared)

    def seal_line(self, major):
        folder = self.root / f"line-{major}"
        folder.mkdir(exist_ok=True)
        (folder / "line.json").write_text(json.dumps(self.payloads[major]))
        self.seals[major] = ci.digest(folder)

    def collect(self):
        return ci.collect(self.prepared, self.digest, self.root, self.seals, self.root / "results")

    def test_requires_exactly_three_fresh_receipts_and_all_checks(self):
        self.assertEqual(0, self.collect())
        report = json.loads((self.root / "results" / self.report["runId"] / "report.json").read_text())
        self.assertEqual("PASS", report["status"])
        self.assertEqual(set(ci.GATE.VERIFY_CHECKS), set(report["checks"]))
        self.assertEqual(["1.0.x", "2.0.x", "3.0.x"],
                         [r["version"] for r in report["checks"]["scenario-execution"]["lines"]])

    def test_keeps_blocked_baseline_and_independent_failures(self):
        self.report["checks"]["scenario-matrix"]["status"] = "BLOCKED"
        self.seal_prepare()
        for major in self.payloads:
            self.payloads[major]["prepared"] = self.digest
            self.seal_line(major)
        self.assertEqual(1, self.collect())
        result = self.root / "results" / self.report["runId"] / "report.json"
        self.assertEqual("BLOCKED", json.loads(result.read_text())["status"])

    def test_rejects_tampered_artifact_missing_line_or_missing_output(self):
        (self.root / "line-17" / "out.log").write_text("replayed")
        with self.assertRaises(ValueError):
            self.collect()
        (self.root / "line-17" / "out.log").unlink()
        (self.root / "line-17" / "line.json").unlink()
        with self.assertRaises(ValueError):
            self.collect()
        self.seal_line(17)
        self.seals[17] = ""
        with self.assertRaises(ValueError):
            self.collect()

    def test_rejects_stale_proof_wrong_jdk_and_wrong_input_even_if_sealed(self):
        item = self.payloads[17]
        for key, value in [("runId", "b" * 32), ("prepared", "f" * 64), ("version", "3.0.x"),
                           ("jdk", {"version": "8"}), ("input", self.inputs[0]),
                           ("checks", {"reactor-17": {"status": "PASS"}})]:
            with self.subTest(key=key), patch.dict(item, {key: value}):
                self.seal_line(17)
                with self.assertRaises(ValueError):
                    self.collect()

    def test_rejects_changed_preparation_and_extra_or_missing_checks(self):
        self.report["checks"]["scenario-matrix"]["status"] = "FAIL"
        (self.prepared / "preparation.json").write_text(json.dumps(self.report))
        with self.assertRaises(ValueError):
            self.collect()
        del self.report["checks"]["effective-17"]
        self.seal_prepare()
        with self.assertRaises(ValueError):
            ci.load_prepared(self.prepared, self.digest)

    def test_failed_reactor_or_failed_named_test_cannot_pass(self):
        self.payloads[21]["checks"]["reactor-21"]["status"] = "FAIL"
        self.payloads[8]["scenarios"]["status"] = "FAIL"
        self.seal_line(21)
        self.seal_line(8)
        self.assertEqual(1, self.collect())
        final = self.root / "results" / self.report["runId"] / "report.json"
        checks = json.loads(final.read_text())["checks"]
        self.assertEqual("FAIL", checks["reactor-21"]["status"])
        self.assertEqual("FAIL", checks["scenario-execution"]["status"])

    def test_preparation_stops_before_reactors_and_still_requires_effective_poms(self):
        roots = [self.root / version for _, version in ci.GATE.EXPECTED]
        for path in roots:
            path.mkdir()
            (path / "pom.xml").touch()
            (path / "mvnw").touch()
        policy = self.root / "policy.json"
        policy.write_text("{}")
        baseline = self.root / "baseline.json"
        baseline.write_text("{}")

        def fake_execute(name, command, stage, checks, **kwargs):
            checks[name] = {"status": "PASS"}
            return True

        args = ci.GATE.parse_args([
            "--roots", *map(str, roots), "--jdks", *map(str, roots),
            "--expected-shas", *self.report["expectedShas"], "--policy", str(policy),
            "--scenario-baseline", str(baseline), "--output", str(self.root / "proof"),
            "--phase", "verify",
        ])
        scope = ci.GATE.run.__globals__
        with patch.dict(scope, {
            "validate_checkout": lambda *_: None, "jdk_info": lambda _, m: {"version": str(m)},
            "git_input": lambda root: self.inputs[roots.index(root)],
            "value_probe_classpaths": lambda _: [],
            "baseline_result": lambda *_: {"status": "BLOCKED"},
            "execute": fake_execute,
            "run_line": lambda *_: self.fail("reactor ran inside preparation"),
        }):
            self.assertEqual(0, ci.GATE.run(args, prepare=ci.prepare))
        self.assertFalse(list(args.output.rglob("report.json")))
        digest = (self.root / "outputs").read_text().strip().split("=")[1]
        report = ci.load_prepared(args.output / "prepared", digest)
        self.assertEqual("PREPARED", report["status"])
        self.assertEqual("BLOCKED", report["checks"]["scenario-matrix"]["status"])

    def test_reactor_binds_the_prepared_input_and_uses_an_isolated_redis(self):
        major = 17
        source = self.inputs[1]
        java = {"version": "17"}
        line = self.root / "second"
        (self.prepared / "scenario-matrix.json").write_text('{"scenarios":[]}')
        self.seal_prepare()

        def fake_run(index, root, jdk, output, checks, redis):
            self.assertEqual(1, index)
            self.assertEqual("redis://127.0.0.1:16379", redis)
            checks.update(self.payloads[major]["checks"])
            return 42

        with patch.object(ci.GATE, "validate_checkout") as checkout, \
                patch.object(ci.GATE, "git_input", side_effect=[source, source, source, self.inputs[0]]), \
                patch.object(ci.GATE, "jdk_info", return_value=java), \
                patch.object(ci.GATE, "run_line", side_effect=fake_run), \
                patch.object(ci.GATE, "scenario_test_reports",
                             return_value=self.payloads[major]["scenarios"]) as scenarios:
            self.assertEqual(0, ci.run_line(self.prepared, self.digest, major, line, self.root, line))
            checkout.assert_called_once_with(line, "2.0.x", source["sha"])
            scenarios.assert_called_once_with(line, [], "2.0.x", 42)
            with self.assertRaisesRegex(ValueError, "changed during verification"):
                ci.run_line(self.prepared, self.digest, major, line, self.root, self.root / "late")
        self.assertFalse((self.root / "late" / "line.json").exists())
        self.assertEqual("seal_17=" + ci.digest(line), (self.root / "outputs").read_text().strip())

    def test_command_records_elapsed_time_even_on_failure(self):
        checks = {}
        command = [sys.executable, "-c", "raise SystemExit(7)"]
        self.assertFalse(ci.GATE.execute("failure", command, self.root, checks))
        self.assertEqual(7, checks["failure"]["exitCode"])
        self.assertGreaterEqual(checks["failure"]["elapsedSeconds"], 0)

    def test_workflow_keeps_required_job_and_time_limit(self):
        workflow = (Path(__file__).parents[1] / ".github/workflows/three-line-convergence.yml").read_text()
        self.assertIn("fail-fast: false", workflow)
        self.assertIn("needs: [convergence, reactor]", workflow)
        self.assertIn("name: convergence\n", workflow)
        self.assertIn("needs.reactor.result", workflow)
        self.assertIn("if: always()", workflow)
        self.assertEqual(3, workflow.count("if-no-files-found: error"))
        self.assertNotIn("pull_request", workflow)
        self.assertIn("ref: ${{ needs.convergence.outputs[matrix.revision] }}", workflow)
        self.assertIn("16379:6379", workflow)
        self.assertIn("if: always()\n    needs: [convergence, reactor]", workflow)
        self.assertIn('test "$PREPARATION" = success && test "$REACTORS" = success', workflow)
        self.assertIn("scripts/test_three_line_ci.py", workflow)
        self.assertNotIn("continue-on-error:", workflow)
        self.assertEqual(2, workflow.count("timeout-minutes: 180"))
        for major in (8, 17, 21):
            self.assertIn(f"major: {major}\n", workflow)
            self.assertIn("needs.reactor.outputs.seal_" + str(major), workflow)
