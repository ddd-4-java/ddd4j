"""检查 Git 跟踪文件的 NVD 配置，只输出位置，不打印匹配内容。"""
from pathlib import Path
import re
import subprocess
import sys

ENV_NAME = 'NVD_API_KEY'
SETTING = re.compile(
    r'(?i)(?<![\w])(?:-D)?(?P<key>nvd[._-]?api[._-]?key(?:EnvironmentVariable)?)'
    r"""['"]?\s*(?P<op>:|=(?!=)|>)""")
SECRET = re.compile(r'\$\{\{\s*secrets\.NVD_API_KEY\s*\}\}')


def violations(text):
    for item in SETTING.finditer(text):
        key = item['key']
        tail = text[item.end():].lstrip()
        if item['op'] == '>':
            if item.start() < 1 or text[item.start()-1] != '<':
                continue
            value = tail.partition('<')[0].strip()
        else:
            value = tail.split('\n', 1)[0].strip()
            if value.startswith(('"', "'")):
                value = value[1:].partition(value[0])[0]
        if key == 'nvdApiKeyEnvironmentVariable' and value == ENV_NAME:
            continue
        if key == ENV_NAME and SECRET.fullmatch(value):
            continue
        yield text.count('\n', 0, item.start()) + 1


def check(paths):
    failed = False
    for path in paths:
        if path.is_symlink() or not path.is_file():
            continue
        raw = path.read_bytes()
        if b'\0' in raw[:8192]:
            continue
        for line in violations(raw.decode('utf-8', errors='replace')):
            print(f'{path}:{line}: 禁止内联 NVD 密钥，请使用 NVD_API_KEY 环境变量引用', file=sys.stderr)
            failed = True
    return int(failed)


if __name__ == '__main__':
    files = subprocess.check_output(['git', 'ls-files', '-z']).decode().split('\0')
    sys.exit(check(Path(name) for name in files if name))
