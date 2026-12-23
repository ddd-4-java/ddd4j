"""核对三条维护线的 Maven 依赖输入，不把发布 revision 或 XML 排版当成依赖升级。"""
import argparse
import hashlib
import json
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
LOCK = Path('config/dependencies/frozen-inputs.json')


def model(node):
    tag = node.tag.rsplit('}', 1)[-1]
    text = (node.text or '').strip()
    return [tag, sorted(node.attrib.items()), text, [model(child) for child in node]]


def inputs(root):
    files = subprocess.check_output(['git', 'ls-files', '-z', 'pom.xml', '*/pom.xml'], cwd=root)
    result = {}
    for name in sorted(files.decode().strip('\0').split('\0')):
        pom = ET.parse(root / name).getroot()
        for node in pom.iter():
            node.tag = node.tag.rsplit('}', 1)[-1]
        # Maven 坐标、父版本、profile 激活条件、BOM、插件与排除项都影响解析。
        revision = pom.find('./properties/revision')
        if revision is not None and name == 'pom.xml':
            revision.text = '${revision}'
        groups = {}
        for group in [pom, *pom.findall('./profiles/profile')]:
            key = 'project' if group is pom else 'profile:' + group.findtext('id', '')
            if key in groups:
                raise ValueError(f'duplicate Maven profile in {name}')
            groups[key] = [model(node) for node in group if node.tag in {
                'activation', 'parent', 'properties', 'dependencyManagement', 'dependencies',
                'repositories', 'pluginRepositories', 'build', 'modules', 'packaging',
                'groupId', 'artifactId', 'version'}]
        data = json.dumps(groups, ensure_ascii=False, separators=(',', ':')).encode()
        result[name] = hashlib.sha256(data).hexdigest()
    for name in ('.github/dependency-policy.json', '.mvn/wrapper/maven-wrapper.properties',
                 '.mvn/extensions.xml', '.mvn/maven.config'):
        path = root / name
        if path.exists():
            result[name] = hashlib.sha256(path.read_bytes()).hexdigest()
    return result


def check(root):
    revision = ET.parse(root / 'pom.xml').findtext('./{*}properties/{*}revision', '')
    line = '.'.join(revision.split('.')[:3])
    if line not in ('1.0.x', '2.0.x', '3.0.x'):
        raise ValueError('unknown Maven revision')
    expected = json.loads((root / LOCK).read_text())[line]
    actual = inputs(root)
    changed = sorted(k for k in expected.keys() | actual.keys() if expected.get(k) != actual.get(k))
    if changed:
        raise ValueError(f'{line} dependency inputs changed: ' + ', '.join(changed))
    print(f'{line} dependency baseline verified ({len(actual)} inputs)')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('roots', nargs='*', type=Path, default=[ROOT])
    args = parser.parse_args()
    for root in args.roots:
        check(root.resolve())
