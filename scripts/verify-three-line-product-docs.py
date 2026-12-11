#!/usr/bin/env python3
"""检查三线共同产品文档正文与本地文档、脚本、图片链接。"""

import argparse
import hashlib
import json
from pathlib import Path
import re
from urllib.parse import unquote, urlsplit


DOCUMENTS = (
    "5、ddd4j-技术方案与路线.md",
    "6、ddd4j-产品与版本规划.md",
    "7、ddd4j-领域模型设计.md",
    "8、ddd4j-Architecture.zh_CN.md",
    "8、ddd4j-1.0.x-Architecture.zh_CN.md",
    "auth-satoken.md",
    "webmvc-flow.md",
    "webflux-flow.md",
    "cqrs-es-base-capabilities.md",
    "architecture/architecture.md",
    "superpowers/historical-evidence-index.md",
)
ROOT_REDIRECTS = DOCUMENTS[:4]
# JDK17 已删除的四个根跳转页可缺席；docs/ 正文和指向旧页的真实链接仍严格检查。
OPTIONAL_MIDDLE_ROOT_REDIRECTS = frozenset((
    "5、ddd4j-技术方案与路线.md",
    "6、ddd4j-产品与版本规划.md",
    "7、ddd4j-领域模型设计.md",
    "8、ddd4j-Architecture.zh_CN.md",
))
SHARED_SAMPLE_DOCUMENTS = (
    "ddd4j-samples/ddd4j-sample-quarkus-satoken/README.md",
    "ddd4j-samples/ddd4j-sample-quarkus-shiro/README.md",
)
SHARED_GUIDE_SECTIONS = {
    "REFACTOR_MIGRATION.md": "\n---\n\n## 历史迁移记录\n",
    "ddd4j-samples/README.md": "\n## 历史验收记录\n",
}
LINK = re.compile(r'(?:\]\(([^)]+)\)|(?:href|src)=["\']([^"\']+)["\'])')
LOCAL_FILE_SUFFIXES = frozenset((".md", ".py", ".sh", ".png", ".jpg", ".jpeg", ".gif", ".svg", ".webp"))


def local_markdown_links(document: Path, content: str):
    for match in LINK.finditer(content):
        raw = (match.group(1) or match.group(2)).strip().split(" ", 1)[0]
        parsed = urlsplit(raw)
        if parsed.scheme or parsed.netloc or not parsed.path:
            continue
        path = unquote(parsed.path)
        if Path(path).suffix.lower() in LOCAL_FILE_SUFFIXES:
            yield raw, (document.parent / path).resolve()


def check(roots: list[Path], output: Path) -> int:
    differences = {}
    broken_links = []
    hashes = {}
    shared = (*("docs/" + name for name in DOCUMENTS), *SHARED_SAMPLE_DOCUMENTS, *SHARED_GUIDE_SECTIONS)
    shared_content = {}
    for relative in shared:
        values = []
        for root in roots:
            document = root / relative
            if not document.is_file():
                values.append("MISSING")
                continue
            content = document.read_bytes()
            if relative in SHARED_GUIDE_SECTIONS:
                content = content.partition(SHARED_GUIDE_SECTIONS[relative].encode("utf-8"))[0]
            shared_content[document] = content
            values.append(hashlib.sha256(content).hexdigest())
        hashes[relative] = values
        if len(set(values)) != 1 or "MISSING" in values:
            differences[relative] = values
    redirects = tuple(name for name in ROOT_REDIRECTS
                      if any((root / name).exists() or (root / name).is_symlink()
                             for root in roots))
    for name in redirects:
        expected = f"# 文档已迁移\n\n请阅读 [{name}](docs/{name})。\n"
        values = []
        mismatched = False
        for index, root in enumerate(roots):
            document = root / name
            values.append(hashlib.sha256(document.read_bytes()).hexdigest() if document.is_file() else "MISSING")
            if (index == 1 and name in OPTIONAL_MIDDLE_ROOT_REDIRECTS
                    and not document.exists() and not document.is_symlink()):
                continue
            if not document.is_file() or document.read_text(encoding="utf-8") != expected:
                mismatched = True
        hashes[name] = values
        if mismatched:
            differences[name] = values
    for index, root in enumerate(roots):
        for relative in ("README.md", "README.en.md", *redirects, *shared):
            document = root / relative
            if not document.is_file():
                if (index == 1 and relative in OPTIONAL_MIDDLE_ROOT_REDIRECTS
                        and not document.exists() and not document.is_symlink()):
                    continue
                broken_links.append({"root": str(root), "source": relative, "target": "MISSING"})
                continue
            content = (shared_content[document].decode("utf-8")
                       if document in shared_content else document.read_text(encoding="utf-8"))
            for raw, target in local_markdown_links(document, content):
                if not target.is_file():
                    broken_links.append({"root": str(root), "source": relative, "target": raw})
    status = "FAIL" if differences or broken_links else "PASS"
    report = {"schemaVersion": 1, "status": status, "roots": list(map(str, roots)),
              "documents": hashes, "differences": differences, "brokenLinks": broken_links}
    output.mkdir(parents=True, exist_ok=True)
    (output / "product-docs.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n",
                                              encoding="utf-8")
    print(f"product-docs={status} differences={len(differences)} broken-links={len(broken_links)}")
    return 0 if status == "PASS" else 1


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--roots", nargs=3, type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    return check([root.resolve() for root in args.roots], args.output)


if __name__ == "__main__":
    raise SystemExit(main())
