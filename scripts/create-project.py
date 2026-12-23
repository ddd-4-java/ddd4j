#!/usr/bin/env python3
"""从当前维护线生成独立业务项目。模板只替换显式标记，不执行表达式。"""
import argparse
from pathlib import Path
import re
import shutil
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
TEMPLATE = ROOT / "templates/project"
KEYWORDS = set("""
abstract assert boolean break byte case catch char class const continue default do double
else enum extends final finally float for goto if implements import instanceof int interface
long native new package private protected public return short static strictfp super switch
synchronized this throw throws transient try void volatile while true false null _
""".split())


def properties(pom):
    return {item.tag.split("}")[-1]: item.text for item in ET.parse(pom).find("{*}properties")}


def standards():
    rows = re.findall(r"^\| (DDD4J-\d\d|R\d\d) \| ([^|]+) \|", (ROOT / "AGENTS.md").read_text(encoding="utf-8"), re.M)
    expected = [f"DDD4J-{n:02d}" for n in range(1, 9)] + [f"R{n:02d}" for n in range(1, 11)]
    if [name for name, rule in rows] != expected or any(not rule.strip() for name, rule in rows):
        raise ValueError("根 AGENTS.md 的八条原则或十条审查标准缺失、重复或顺序错误")
    return dict(rows)


def generate(args):
    target = args.output.absolute()
    if target.exists() or target.is_symlink():
        raise ValueError(f"目标必须是新目录，拒绝覆盖 {target}")
    package = args.package or args.group_id + "." + args.artifact_id.replace("-", "")
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_-]*", args.artifact_id):
        raise ValueError("artifactId 应以字母开头，只使用字母、数字、下划线或短横线")
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_-]*(\.[A-Za-z][A-Za-z0-9_-]*)*", args.group_id):
        raise ValueError("groupId 格式错误")
    if any(not re.fullmatch(r"[a-z][a-z0-9_]*", part) or part in KEYWORDS for part in package.split(".")):
        raise ValueError("请用 --package 指定有效的小写 Java 包名，不能使用保留字")
    values = properties(ROOT / "pom.xml")
    values.update(properties(ROOT / "ddd4j-dependencies/pom.xml"))
    selected = args.ddd4j_version or values["revision"]
    line = re.fullmatch(r"(\d+\.\d+\.x)\.[A-Za-z0-9][A-Za-z0-9._-]*", values["revision"])
    if line is None or not re.fullmatch(re.escape(line.group(1)) + r"\.[A-Za-z0-9][A-Za-z0-9._-]*", selected):
        raise ValueError("--ddd4j-version 必须与所在维护线一致")
    values.update(standards())
    if values["java.version"] == "1.8":
        values["compiler.release.property"] = (
            "<maven.compiler.source>1.8</maven.compiler.source>\n"
            "        <maven.compiler.target>1.8</maven.compiler.target>")
    else:
        values["compiler.release.property"] = (
            f"<maven.compiler.release>{values['java.version']}</maven.compiler.release>")
    values.update(group=args.group_id, artifact=args.artifact_id, package=package,
                  package_path=package.replace(".", "/"), version=selected)
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as staging:
        output = Path(staging) / "project"
        for source in sorted(TEMPLATE.rglob("*.tpl")):
            relative = source.relative_to(TEMPLATE).with_suffix("")
            path = output / str(relative).replace("__package__", values["package_path"])
            path.parent.mkdir(parents=True, exist_ok=True)
            text = re.sub(r"@@([\w.-]+)@@", lambda match: values[match[1]], source.read_text(encoding="utf-8"))
            if "@@" in text:
                raise ValueError(f"未替换的模板标记 {relative}")
            path.write_text(text, encoding="utf-8")
        for name in ("mvnw", "mvnw.cmd", ".mvn/wrapper/maven-wrapper.properties"):
            (output / name).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ROOT / name, output / name)
        if not (output / "pom.xml").is_file():
            raise ValueError("缺少项目模板")
        output.rename(target)
    print(f"已生成 {target}，进入项目后执行 python3 scripts/verify.py")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="新工程目录，不覆盖已有目录")
    parser.add_argument("--group-id", required=True)
    parser.add_argument("--artifact-id", required=True)
    parser.add_argument("--package", help="默认使用 groupId 加去掉短横线的 artifactId")
    parser.add_argument("--ddd4j-version", help="已验证的同线版本，默认取当前主 POM 的 revision")
    try:
        generate(parser.parse_args())
    except (ValueError, OSError, KeyError) as error:
        parser.error(str(error))
