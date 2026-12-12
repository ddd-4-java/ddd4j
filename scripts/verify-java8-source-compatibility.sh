#!/usr/bin/env bash
set -euo pipefail

# 扫描范围：JDK8 反应堆内的全部模块目录
DIRS=(ddd4j-*/)

# 以下两个模块不在 JDK8 反应堆内（尚未完成 Java 8 移植，见 ddd4j-extensions/pom.xml 注释）；
# 重新纳入反应堆时请删除这两条排除。
EXCLUDES=(-g '!ddd4j-extensions/ddd4j-extension-qlexpress/**' -g '!ddd4j-extensions/ddd4j-mq-mqtt-mica/**')

if rg -n -g '*.java' "${EXCLUDES[@]}" '@Deprecated\([^)]*(since|forRemoval)' "${DIRS[@]}"; then
  echo "Java 8 source compatibility violation: Deprecated.since/forRemoval requires Java 9 or newer." >&2
  exit 1
fi

if rg -n -g 'package-info.java' "${EXCLUDES[@]}" '@deprecated' "${DIRS[@]}"; then
  echo "Java 8 source compatibility violation: package-info @deprecated is rejected by javac 8." >&2
  exit 1
fi

if rg -n -g '*.java' "${EXCLUDES[@]}" '^[[:space:]]*(public|protected|private)?[[:space:]]*record[[:space:]]+[A-Za-z_]|^[[:space:]]*(public|protected|private)?[[:space:]]*(sealed|non-sealed)[[:space:]]+(class|interface)|case[[:space:]].+->[[:space:]]|\byield[[:space:]]+' "${DIRS[@]}"; then
  echo "Java 8 source compatibility violation: record, sealed, switch expression, or yield is present." >&2
  exit 1
fi

# 复用 record 门禁的词法扫描，区分可执行 API 与 Javadoc 示例，兼顾跨行调用。
python3 - <<'PYTHON'
from pathlib import Path
from scripts.check_no_records import tokens

issues = []
for file in Path('.').glob('ddd4j-*/**/src/**/*.java'):
    if 'target' in file.parts:
        continue
    text = file.read_text(encoding='utf-8')
    if not any(key in text for key in ('of', 'isBlank', 'canAccess', 'toList', '\\u')):
        continue
    stream = list(tokens(text))
    for index, (token, line) in enumerate(stream):
        if token != '(' or index < 2 or stream[index - 2][0] != '.':
            continue
        owner = stream[index - 3][0] if index >= 3 else ''
        method = stream[index - 1][0]
        empty = index + 1 < len(stream) and stream[index + 1][0] == ')'
        if ((owner in {'Map', 'List', 'Set'} and method in {'of', 'copyOf'})
                or empty and method in {'isBlank', 'canAccess', 'toList'} and (owner, method) not in {('Collectors', 'toList'), ('BusinessType', 'toList'), ('StrKit', 'isBlank')}):
            issues.append(f'{file}:{line} Java 8 不支持 {owner}.{method}')
if issues:
    raise SystemExit('\n'.join(issues))
PYTHON

echo "PASS: Java 8 source compatibility"
