"""Partition the single-machine convergence gate across isolated CI runners.

The preparation and each line export a digest separately through trusted GitHub
job outputs. Archives are data only. A partial report is never a passing gate.
"""

import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import shutil
import sys
import tempfile
from types import SimpleNamespace


GATE = SimpleNamespace(**runpy.run_path(str(Path(__file__).with_name("verify-three-line-convergence.py"))))


def line_checks(major):
    required = {f"reactor-{major}", f"capacity-{major}", f"redis-native-{major}"}
    if major == 8:
        required.update(("quarkus-durable-sample-8", "mybatisplus-mysql-8"))
    return required


LINE_CHECKS = set().union(*(line_checks(major) for major, _ in GATE.EXPECTED))
PREPARE_CHECKS = set(GATE.VERIFY_CHECKS) - LINE_CHECKS - {"scenario-execution"}


def digest(directory):
    """Bind the paths and bytes of logs as well as the JSON evidence."""
    result = hashlib.sha256()
    if not directory.is_dir() or directory.is_symlink():
        raise ValueError("missing or unsafe evidence directory")
    for path in sorted(directory.rglob("*")):
        if path.is_symlink():
            raise ValueError("symbolic link in evidence directory")
        if path.is_file():
            result.update(path.relative_to(directory).as_posix().encode() + b"\0")
            result.update(bytes.fromhex(GATE.sha256(path)))
    return result.hexdigest()


def export(directory, name, document, key):
    (directory / name).write_text(json.dumps(document, ensure_ascii=False, indent=2) + "\n",
                                  encoding="utf-8")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as stream:
        print(f"{key}={digest(directory)}", file=stream)


def load_evidence(directory, name, expected):
    if not expected or digest(directory) != expected:
        raise ValueError(f"missing job output or changed evidence for {directory}")
    return json.loads((directory / name).read_text(encoding="utf-8"))


def prepare(stage, report):
    if set(report["checks"]) != PREPARE_CHECKS:
        raise ValueError("incomplete preparation")
    report.update(phase="prepare", status="PREPARED")
    export(stage, "preparation.json", report, "prepared")
    return 0


def load_prepared(stage, seal):
    report = load_evidence(stage, "preparation.json", seal)
    checks = report["checks"]
    if (report["phase"] != "prepare" or report["status"] != "PREPARED"
            or not report["inputStable"] or not re.fullmatch(r"[a-f0-9]{32}", report["runId"])
            or set(checks) != PREPARE_CHECKS or not GATE.reactors_can_run(checks)
            or len(report["roots"]) != 3 or len(report["expectedShas"]) != 3):
        raise ValueError("invalid preparation or missing effective POM")
    for source, sha in zip(report["roots"], report["expectedShas"]):
        if (source["before"] != source["after"] or source["before"]["sha"] != sha
                or not re.fullmatch(r"[a-f0-9]{40}", sha)):
            raise ValueError("preparation contains a mismatched checkout")
    return report


def run_line(prepared, seal, major, root, jdk, output):
    report = load_prepared(prepared, seal)
    index = [i for i, _ in GATE.EXPECTED].index(major)
    version = GATE.EXPECTED[index][1]
    source = report["roots"][index]
    GATE.validate_checkout(root, version, report["expectedShas"][index])
    before = GATE.git_input(root)
    java = GATE.jdk_info(jdk, major)
    if before != source["before"] or java["version"] != source["jdk"]["version"]:
        raise ValueError(f"{version} does not match the prepared source or JDK")
    scenarios = json.loads((prepared / "scenario-matrix.json").read_text(encoding="utf-8"))["scenarios"]
    output.mkdir(parents=True)
    checks = {}
    started = GATE.run_line(index, root, jdk, output, checks, "redis://127.0.0.1:16379")
    observed = GATE.scenario_test_reports(root, scenarios, version, started)
    if major == 8:
        env = {**os.environ, "JAVA_HOME": str(jdk)}
        GATE.verify_quarkus_sample_durable(root, output, checks, env)
        GATE.verify_mybatisplus_mysql_8(root, output, checks, env)
    if before != GATE.git_input(root):
        raise ValueError(f"{version} changed during verification")
    export(output, "line.json", {
        "runId": report["runId"], "version": version, "prepared": seal,
        "jdk": java, "input": before, "checks": checks, "scenarios": observed,
    }, f"seal_{major}")
    return 0 if (observed["status"] == "PASS" and set(checks) == line_checks(major)
                 and all(check["status"] == "PASS" for check in checks.values())) else 1


def collect(prepared, seal, lines, seals, output):
    report = load_prepared(prepared, seal)
    checks = report["checks"]
    results = []
    with tempfile.TemporaryDirectory() as directory:
        stage = Path(directory)
        shutil.copytree(prepared, stage, dirs_exist_ok=True)
        for (major, version), source in zip(GATE.EXPECTED, report["roots"]):
            folder = lines / f"line-{major}"
            line = load_evidence(folder, "line.json", seals[major])
            if (line["runId"] != report["runId"] or line["prepared"] != seal
                    or line["version"] != version or line["input"] != source["before"]
                    or line["jdk"]["version"] != source["jdk"]["version"]
                    or set(line["checks"]) != line_checks(major)
                    or line["scenarios"]["version"] != version
                    or line["scenarios"]["status"] not in ("PASS", "FAIL")):
                raise ValueError(f"invalid or stale evidence for {version}")
            for path in folder.iterdir():
                target = stage / (f"line-{major}.json" if path.name == "line.json" else path.name)
                if target.exists() or not path.is_file():
                    raise ValueError(f"unexpected or duplicate evidence file {path.name}")
                shutil.copyfile(path, target)
            checks.update(line["checks"])
            results.append(line["scenarios"])
        GATE.record_scenarios(stage, checks, results)
        report.update(phase="verify", status=GATE.combined_status(checks, "verify", True))
        return GATE.publish_report(stage, output / report["runId"], report)


def main(argv):
    if argv[0] == "prepare":
        args = GATE.parse_args(argv[1:])
        if args.phase != "verify" or not args.expected_shas or not args.scenario_baseline:
            raise ValueError("matrix requires verify, pinned commits and a scenario baseline")
        return GATE.run(args, prepare=prepare)
    seal = os.environ["PREPARED_SHA256"]
    prepared = Path("evidence/prepared")
    if argv[0] == "line":
        major = int(argv[1])
        return run_line(prepared, seal, major, Path(f"line-{major}").resolve(),
                        Path(os.environ["JAVA_HOME"]).resolve(), Path(f"out/line-{major}"))
    if argv[0] == "collect":
        seals = {major: os.environ[f"SEAL_{major}"] for major, _ in GATE.EXPECTED}
        output = Path("target/three-line-convergence")
        output.mkdir(parents=True)
        for name in ("scenario-baseline.json", "scenario-baseline.commit"):
            shutil.copyfile(prepared.parent / name, output / name)
        if (prepared.parent / "preflight").is_dir():
            shutil.copytree(prepared.parent / "preflight", output / "preflight")
        return collect(prepared, seal, Path("out"), seals, output)
    raise ValueError("unknown matrix phase")


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
