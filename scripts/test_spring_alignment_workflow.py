"""三条线必须进入独立阻断矩阵，并保留失败证据。"""

import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
import zipfile


class SpringWorkflowTest(unittest.TestCase):
    def setUp(self):
        self.workflow = (Path(__file__).resolve().parents[1] /
                         ".github/workflows/spring-version-alignment.yml").read_text()

    def test_push_pr_and_manual_run_cover_all_lines(self):
        self.assertIn("pull_request:", self.workflow)
        self.assertIn("workflow_dispatch:", self.workflow)
        for line in ("1.0.x", "2.0.x", "3.0.x"):
            self.assertGreaterEqual(self.workflow.count("feature/" + line), 2)

    def test_matrix_uses_immutable_target_and_event_checker(self):
        self.assertIn("checker.resolve_matrix", self.workflow)
        self.assertIn("ref: ${{ matrix.sha }}", self.workflow)
        self.assertIn("java-version: ${{ matrix.jdk }}", self.workflow)
        self.assertIn("controller/scripts/verify_spring_version_alignment.py", self.workflow)
        self.assertIn("github.base_ref || github.ref_name", self.workflow)
        self.assertIn("EVENT_SHA: ${{ github.sha }}", self.workflow)

    def test_failure_is_not_suppressed_and_evidence_is_always_uploaded(self):
        self.assertIn("fail-fast: false", self.workflow)
        self.assertNotIn("continue-on-error", self.workflow)
        self.assertNotIn("pull_request_target", self.workflow)
        self.assertIn("if: always()", self.workflow)
        self.assertIn("if-no-files-found: error", self.workflow)


class PinnedMavenInstallTest(unittest.TestCase):
    """Exercise the real wrapper and installer offline using a tiny checksum-pinned fixture."""

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.env = dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}",
                        HOME=str(self.root), MAVEN_USER_HOME=str(self.root),
                        RUNNER_TEMP=str(self.root), TRACE=str(self.root / "trace"))
        for key in ("MVNW_REPOURL", "MVNW_USERNAME", "MVNW_PASSWORD", "MVNW_VERBOSE"):
            self.env.pop(key, None)
        self.fixture("git", """
case "$*" in
  init*) mkdir -p "$3" ;;
  *fetch*) echo "$8" > "$2/head" ;;
  *rev-parse*) cat "$2/head" ;;
esac
""")
        self.fixture("curl", """
echo "fetch" >> "$TRACE"
echo "private transport diagnostics" >&2
case "$*" in
  *archive.apache.org*) test "${FAIL_ALL:-}" != yes || exit 22 ;;
  *) exit 22 ;;
esac
while [ "$1" != "-o" ]; do shift; done
cp "$HOME/download.zip" "$2"
""")
        self.fixture("wget", "exit 1")
        self.fixture("sleep", "exit 0")
        self.project = Path(__file__).resolve().parents[1]
        shutil.copy(self.project / "mvnw", self.root)
        wrapper = self.root / ".mvn/wrapper"
        wrapper.mkdir(parents=True)
        self.properties = wrapper / "maven-wrapper.properties"
        self.archive = self.root / "download.zip"
        with zipfile.ZipFile(self.archive, "w") as archive:
            entry = zipfile.ZipInfo("apache-maven-3.9.16/bin/mvn")
            entry.external_attr = 0o100755 << 16
            archive.writestr(entry, """#!/bin/sh
echo "build" >> "$TRACE"
if [ "${FAIL_BUILD:-}" = yes ]; then
  echo "wget: Failed to fetch https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/ignored"
  exit 31
fi
""")
        checksum = hashlib.sha256(self.archive.read_bytes()).hexdigest()
        script = (self.project / "scripts/install-mybatis-plus-enhance.sh").read_text()
        # Only the test copy trusts the local fixture. Keep SHA verification and extraction real.
        (self.root / "install.sh").write_text(script.replace(
            "5af3b743dd8b876b5c45da33b676251e5f1687712644abb4ee519ca56e1d89ce", checksum))
        self.properties.write_text("distributionUrl=https://repo.maven.apache.org/maven2/org/apache/"
                                   "maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip\n"
                                   f"distributionSha256Sum={checksum}\n")

    def fixture(self, name, body):
        target = self.root / name
        target.write_text("#!/bin/sh\nset -eu\n" + body + "\n")
        target.chmod(0o755)

    def install(self, **env):
        result = subprocess.run(["bash", "install.sh", "1.0.x", "."], cwd=self.root,
                                env={**self.env, **env}, timeout=15,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        self.assertNotIn("private transport diagnostics", result.stdout)
        trace = self.root / "trace"
        events = trace.read_text().splitlines() if trace.exists() else []
        return result.returncode, events

    def test_unknown_distribution_is_not_substituted(self):
        self.properties.write_text(self.properties.read_text().replace("3.9.16", "3.9.99"))
        code, events = self.install()
        self.assertNotEqual(0, code)
        self.assertEqual([], events)

    def test_archive_fallback_populates_real_wrapper_cache(self):
        self.assertEqual((0, ["fetch"] * 2 + ["build"] * 3), self.install())
        self.assertEqual((0, ["fetch"] * 2 + ["build"] * 6), self.install(FAIL_ALL="yes"))

    def test_failed_download_never_starts_a_build(self):
        code, events = self.install(FAIL_ALL="yes")
        self.assertNotEqual(0, code)
        self.assertEqual(["fetch", "fetch"], events)

    def test_corrupt_archive_is_not_executed_or_cached(self):
        self.archive.write_bytes(b"not Maven")
        code, events = self.install()
        self.assertNotEqual(0, code)
        self.assertEqual(["fetch", "fetch"], events)
        self.assertFalse(list(self.root.glob("wrapper/dists/*/*/bin/mvn")))

    def test_wrong_project_pin_rejected_before_download(self):
        content = self.properties.read_text().split("distributionSha256Sum=")[0]
        self.properties.write_text(content + "distributionSha256Sum=" + "0" * 64 + "\n")
        code, events = self.install()
        self.assertNotEqual(0, code)
        self.assertEqual([], events)

    def test_build_failure_is_final_even_if_output_mentions_wget(self):
        self.assertEqual((31, ["fetch", "fetch", "build"]), self.install(FAIL_BUILD="yes"))


if __name__ == "__main__":
    unittest.main()
