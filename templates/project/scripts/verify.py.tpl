#!/usr/bin/env python3
"""本地与 CI 共用一个入口。clean verify 后按类名和方法名验证本次报告。"""
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
REQUIRED = {
    "@@package@@.ConfigContractTest": {
        "inheritedCrudAndAudit",
        "declaredFilterAndStrictCardinality",
        "aggregateRejectsBlankValueAndIgnoresRetry",
        "scopedRegistryRestoresOuterSession",
        "fillsOnlyRequestedPageInOneBatch",
        "rollbackAndTenantIsolation",
    },
    "@@package@@.ArchitectureTest": {"domainStaysIndependentOfHostAndData"},
}


def check_project():
    guide = (ROOT / "AGENTS.md").read_text(encoding="utf-8")
    review = (ROOT / ".github/PULL_REQUEST_TEMPLATE.md").read_text(encoding="utf-8").splitlines()
    for prefix, count in (("DDD4J-", 8), ("R", 10)):
        for i in range(1, count + 1):
            key = f"{prefix}{i:02d}"
            rows = [line.split("|") for line in guide.splitlines() if line.startswith(f"| {key} |")]
            if len(rows) != 1 or len(rows[0]) != 5 or not all(col.strip() for col in rows[0][2:4]):
                raise ValueError(f"AGENTS.md 缺失、重复或未填写 {key}")
            if prefix == "R":
                marker = "##" if i >= 9 else "- [ ]"
                if review.count(f"{marker} {key} {rows[0][2].strip()}") != 1:
                    raise ValueError(f"合并请求模板与 AGENTS.md 的审查问题不一致 {key}")
    for methods in REQUIRED.values():
        for method in methods:
            if method not in guide:
                raise ValueError(f"指南没有指向用例 {method}")
    for filename in ("AGENTS.md", "README.md"):
        for link in re.findall(r"\]\(([^)]+)\)", (ROOT / filename).read_text(encoding="utf-8")):
            if not link.startswith(("#", "https://", "http://", "mailto:")) and not (ROOT / link.split("#")[0]).exists():
                raise ValueError(f"{filename} 本地引用不存在 {link}")


def check_reports():
    location = ROOT / "target/surefire-reports"
    for name, methods in REQUIRED.items():
        path = location / f"TEST-{name}.xml"
        if not path.is_file():
            raise ValueError(f"缺少必需报告 {path.name}")
        report = ET.parse(path).getroot()
        cases = report.findall("testcase")
        if (report.tag != "testsuite" or report.get("name") != name
                or int(report.get("tests", "-1")) != len(cases)
                or any(report.get(attr) != "0" for attr in ("failures", "errors", "skipped"))
                or any(report.find(".//" + tag) is not None for tag in ("skipped", "failure", "error"))):
            raise ValueError(f"报告不完整或存在跳过、失败、错误 {path.name}")
        passed = [case.get("name") for case in cases if case.get("classname") == name]
        for method in methods:
            if passed.count(method) != 1:
                raise ValueError(f"缺少或重复必需用例 {name}.{method}")


def main():
    check_project()
    wrapper = ROOT / ("mvnw.cmd" if os.name == "nt" else "mvnw")
    subprocess.run([str(wrapper), "-B", "-ntp", "clean", "verify"], cwd=ROOT, check=True)
    check_reports()
    print("已核对指南和必需用例报告。R09 和 R10 仍需审阅调用方与首次接入过程。")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, ET.ParseError, subprocess.CalledProcessError) as error:
        sys.exit(f"DDD4J 验证失败 {error}")
