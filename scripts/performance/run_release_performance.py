#!/usr/bin/env python3
"""Build baseline and candidate on the same CI runner and run real A/B scenario benchmarks."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import statistics
import subprocess
import tempfile
import xml.etree.ElementTree as ET


def run(cmd, cwd, env, timeout=1800):
    result = subprocess.run(cmd, cwd=cwd, env=env, capture_output=True, text=True, timeout=timeout)
    if result.returncode != 0:
        raise SystemExit(f"command failed ({result.returncode}): {' '.join(cmd)}\n{result.stdout[-4000:]}\n{result.stderr[-4000:]}")
    return result.stdout


def project_version(root):
    pom = ET.parse(root / "pom.xml").getroot()
    rev = pom.findtext("./{*}properties/{*}revision")
    return rev or pom.findtext("{*}version")


def build_and_classpath(name, root, sha, version, m2, compile_java, runtime_java, harness_src):
    env = dict(os.environ, JAVA_HOME=str(compile_java))
    wrapper = root / "mvnw"
    mvn = ["bash", str(wrapper)] if wrapper.exists() else ["mvn"]
    modules = ":ddd4j-mq-core,:ddd4j-web-core,:ddd4j-cache"
    run(mvn + ["-B", "-ntp", "-Dgpg.skip=true", "-Dmaven.test.skip=true", "-Dmaven.javadoc.skip=true",
               "-Dmaven.repo.local=" + str(m2), "-pl", modules, "-am", "install"], root, env, 2700)
    runtime_env = dict(os.environ, JAVA_HOME=str(runtime_java))
    work = Path(tempfile.mkdtemp(prefix=f"{name}-perf-", dir=os.environ.get("RUNNER_TEMP", "/tmp")))
    pom = ET.Element("project")
    ET.SubElement(pom, "modelVersion").text = "4.0.0"
    ET.SubElement(pom, "groupId").text = "io.ddd4j.benchmark"
    ET.SubElement(pom, "artifactId").text = "consumer-" + name
    ET.SubElement(pom, "version").text = "1.0"
    ds = ET.SubElement(pom, "dependencies")
    for artifact in ("ddd4j-mq-core", "ddd4j-web-core", "ddd4j-cache"):
        d = ET.SubElement(ds, "dependency")
        ET.SubElement(d, "groupId").text = "io.ddd4j"
        ET.SubElement(d, "artifactId").text = artifact
        ET.SubElement(d, "version").text = version
    pom_path = work / "pom.xml"
    ET.ElementTree(pom).write(pom_path, encoding="utf-8", xml_declaration=True)
    cp_file = work / "classpath.txt"
    run(mvn + ["-B", "-ntp", "-Dmaven.repo.local=" + str(m2),
               "org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath",
               f"-Dmdep.outputFile={cp_file}"], work, runtime_env, 900)
    cp = cp_file.read_text().strip()
    classes = work / "harness-classes"
    classes.mkdir()
    javac = str(runtime_java / "bin/javac")
    java = str(runtime_java / "bin/java")
    run([javac, "-encoding", "UTF-8", "-cp", cp, "-d", str(classes), str(harness_src)], work, runtime_env, 300)
    return [java, "-Xms256m", "-Xmx512m", "-cp", f"{classes}{os.pathsep}{cp}", "ReleasePerformanceHarness"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--candidate-dir", required=True, type=Path)
    parser.add_argument("--baseline-dir", required=True, type=Path)
    parser.add_argument("--candidate-sha", required=True)
    parser.add_argument("--baseline-sha", required=True)
    parser.add_argument("--baseline-version", required=True)
    parser.add_argument("--m2-repo", required=True, type=Path)
    parser.add_argument("--compile-java-home", required=True, type=Path)
    parser.add_argument("--runtime-java-home", required=True, type=Path)
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--warmup", type=int, default=80)
    parser.add_argument("--measurements", type=int, default=120)
    parser.add_argument("--repeats", type=int, default=3)
    parser.add_argument("--batch-size", type=int, default=24)
    args = parser.parse_args()
    if args.baseline_version.upper().endswith("SNAPSHOT"):
        raise SystemExit("baseline version must be non-SNAPSHOT")
    harness_src = Path(__file__).resolve().parent / "ReleasePerformanceHarness.java"
    if not harness_src.exists():
        raise SystemExit(f"harness source missing: {harness_src}")
    args.m2_repo.mkdir(parents=True, exist_ok=True)
    args.output_dir.mkdir(parents=True, exist_ok=True)
    candidates = build_and_classpath("candidate", args.candidate_dir.resolve(), args.candidate_sha,
                                    project_version(args.candidate_dir.resolve()), args.m2_repo,
                                    args.compile_java_home.resolve(), args.runtime_java_home.resolve(), harness_src)
    baselines = build_and_classpath("baseline", args.baseline_dir.resolve(), args.baseline_sha,
                                   project_version(args.baseline_dir.resolve()), args.m2_repo,
                                   args.compile_java_home.resolve(), args.runtime_java_home.resolve(), harness_src)
    runtime_env = dict(os.environ, JAVA_HOME=str(args.runtime_java_home.resolve()))
    scenario_names = ["mq-outbox-dispatch", "idempotency-lease", "web-request-contract"]
    samples = {name: {"baseline": [], "candidate": []} for name in scenario_names}
    raw = []
    for scenario in scenario_names:
        for rep in range(args.repeats):
            order = [("baseline", baselines), ("candidate", candidates)]
            if rep % 2 == 1:
                order.reverse()
            for side, prefix in order:
                cmd = prefix + [scenario, str(args.warmup), str(args.measurements), str(args.batch_size)]
                out = run(cmd, args.output_dir, runtime_env, 900).strip()
                metrics = json.loads(out.splitlines()[-1])
                samples[scenario][side].append(metrics)
                raw.append(f"{scenario} {side} repeat={rep} command={' '.join(cmd)}\n{out}\n")
    raw_text = "".join(raw)
    raw_path = args.output_dir / "raw-benchmark-output.txt"
    raw_path.write_text(raw_text, encoding="utf-8")
    command_text = (f"python3 scripts/performance/run_release_performance.py --baseline {args.baseline_sha} "
                    f"--candidate {args.candidate_sha} --runtime-jdk {args.runtime_java_home} "
                    f"warmup={args.warmup} measurements={args.measurements} repeats={args.repeats} batchSize={args.batch_size}\n")
    (args.output_dir / "generator-command.txt").write_text(command_text, encoding="utf-8")
    (args.output_dir / "benchmark-harness-source.txt").write_bytes(harness_src.read_bytes())
    (args.output_dir / "benchmark-runner-source.txt").write_bytes(Path(__file__).read_bytes())
    java_version = samples[scenario_names[0]]["candidate"][0]["javaVersion"]
    scenarios = []
    for name in scenario_names:
        base_runs = samples[name]["baseline"]
        cand_runs = samples[name]["candidate"]
        base_metrics = {
            "p95Millis": round(statistics.median(x["p95Millis"] for x in base_runs), 6),
            "throughputPerSecond": round(statistics.median(x["throughputPerSecond"] for x in base_runs), 4),
            "rssMegabytes": round(statistics.median(x["rssMegabytes"] for x in base_runs), 3),
        }
        scenarios.append({
            "name": name,
            "p95Millis": round(statistics.median(x["p95Millis"] for x in cand_runs), 6),
            "throughputPerSecond": round(statistics.median(x["throughputPerSecond"] for x in cand_runs), 4),
            "rssMegabytes": round(statistics.median(x["rssMegabytes"] for x in cand_runs), 3),
            "baseline": base_metrics,
        })
    report = {
        "schemaVersion": "1.0",
        "reportKind": "ddd4j-performance",
        "commit": args.candidate_sha,
        "baseline": {"version": args.baseline_version, "commit": args.baseline_sha},
        "environment": {
            "runnerId": os.environ.get("RUNNER_NAME") or os.environ.get("HOSTNAME") or "github-hosted-runner",
            "javaVersion": java_version,
            "warmupIterations": args.warmup,
            "measurementIterations": args.measurements,
        },
        "generator": {"command": command_text.strip()},
        "rawOutputSha256": hashlib.sha256(raw_text.encode("utf-8")).hexdigest(),
        "scenarios": scenarios,
    }
    (args.output_dir / "performance-report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
