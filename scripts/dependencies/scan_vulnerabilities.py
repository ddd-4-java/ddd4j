#!/usr/bin/env python3
"""Scan resolved reactor dependencies and every managed BOM release without an NVD key."""

import argparse
import csv
import json
import os
import re
import subprocess
import shutil
from pathlib import Path
import sys
import tempfile
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from create_managed_bom_sbom import create_sbom
from verify_weekly_vulnerability_report import verify_report


def vulnerability_score(row):
    scores = []
    for source in (row.get('CVSS') or {}).values():
        if isinstance(source, dict):
            scores.extend(value for key, value in source.items()
                          if key.endswith('Score') and isinstance(value, (int, float)) and value > 0)
    if scores:
        return max(scores)
    return {'CRITICAL': 9.0, 'HIGH': 7.0, 'MEDIUM': 4.0, 'LOW': 0.1}.get(row.get('Severity'), 10.0)


def release_policy(branch, threshold, revision):
    """按项目版本选线，PR 目标和维护线不能与实际构建版本矛盾。"""
    if not 0 <= threshold <= 10:
        raise ValueError('Invalid CVSS threshold')
    target = branch.removeprefix('refs/heads/').removeprefix('feature/')
    match = re.match(r'^([123])\.0\.(?:x|[0-9]+)(?:[.\-]|$)', revision)
    if not match:
        raise ValueError('Cannot identify DDD4J release line from revision')
    line = match[1] + '.0.x'
    if target in ('1.0.x', '2.0.x', '3.0.x') and line != target:
        raise ValueError(f'Branch {branch} disagrees with revision {revision}')
    return line, min(threshold, 0 if line == '3.0.x' else 7)


def count_findings(report, threshold):
    results = json.loads(report.read_text(encoding='utf-8')).get('Results')
    if not isinstance(results, list) or not results:
        raise ValueError('Missing Trivy results')
    count = 0
    for result in results:
        rows = result.get('Vulnerabilities', [])
        if not isinstance(rows, list) or any(not isinstance(row, dict) for row in rows):
            raise ValueError('Malformed Trivy findings')
        count += sum(threshold == 0 or vulnerability_score(row) >= threshold for row in rows)
    return count


def review_legacy_findings(path, line, reports, publication=False):
    """逐范围核对登记。Verify 与发布共用复核时还须确认风险及上游候选未变化。"""
    known = {}
    if path.is_file():
        with path.open(encoding='utf-8') as source:
            for row in csv.DictReader(source, delimiter='\t'):
                if row['line'] != line:
                    continue
                if not all((row.get(field) or '').strip() for field in ('reason', 'review')):
                    raise ValueError('Missing compatibility rationale')
                for scope in row['scope'].split(','):
                    key = (scope, row['coordinate'], row['version'], row['advisory'])
                    if scope not in ('reactor', 'managed') or key in known:
                        raise ValueError(f'Invalid or duplicate compatibility review: {key}')
                    known[key] = row
    missing = set()
    decisions = []
    for scope, report in reports:
        for result in json.loads(report.read_text(encoding='utf-8'))['Results']:
            for row in result.get('Vulnerabilities', []):
                key = (scope, row['PkgName'], row['InstalledVersion'], row['VulnerabilityID'])
                review = known.get(key)
                matched = review is not None
                if publication:
                    severity = row.get('Severity')
                    fixes = row.get('FixedVersion') or '未列出'
                    matched = (matched and severity in ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')
                               and severity == review.get('severity') and fixes == review.get('upstream_fix'))
                    decisions.append(dict(scope=scope, coordinate=key[1], version=key[2], advisory=key[3],
                                          severity=severity, upstream_fix=fixes, score=vulnerability_score(row),
                                          decision='retained' if matched else 'blocked',
                                          reason=review['reason'] if matched else '',
                                          review=review['review'] if matched else ''))
                if not matched:
                    missing.add(key)
    for key in sorted(missing):
        print('Unreviewed dependency finding:', *key)
    if publication:
        target = reports[0][1].parent / 'compatibility-publication.json'
        target.write_text(json.dumps(dict(line=line, findings=decisions), ensure_ascii=False, indent=2),
                          encoding='utf-8')
    return len(missing)


def evaluate_reports(path, line, reports, threshold, publication=False):
    """保留原始告警计数，兼容线的 Verify 与 Maven 发布使用相同的逐项复核结果。"""
    if [scope for scope, _ in reports] != ['reactor', 'managed']:
        raise ValueError('Both dependency inventories are required')
    compatibility = line in ('1.0.x', '2.0.x')
    if not compatibility:
        threshold = 0
    findings = 0
    for scope, report in reports:
        total = count_findings(report, 0)
        blocked = count_findings(report, threshold)
        print(f'{line} {scope} findings={total} blocking={blocked}')
        findings += blocked
    print(f'Trivy findings at CVSS {threshold} or higher: {findings}')
    if compatibility:
        reviewed_release = publication and threshold == 7
        missing = review_legacy_findings(path, line, reports, reviewed_release)
        if reviewed_release:
            print(f'{line} Verify / Maven publication: unreviewed={missing}, see compatibility-publication.json')
            return int(missing > 0)
        if missing:
            return 1
    return int(findings > 0)


def reactor_revision(root):
    """读取当前工程版本。独立消费者必须按该版本解析候选构件。"""
    pom = ET.parse(root / 'pom.xml').getroot()
    revision = pom.findtext('./{*}properties/{*}revision') or pom.findtext('{*}version') or ''
    return revision.strip()


def effective_model(root, output):
    """解析发布 BOM 的 import，保留原始声明，禁止回退到仅扫描直接依赖。"""
    model = output / 'effective-dependencies.xml'
    model.unlink(missing_ok=True)
    env = os.environ.copy()
    if env.get('BUILD_JAVA_HOME'):
        env['JAVA_HOME'] = env['BUILD_JAVA_HOME']
        env['PATH'] = str(Path(env['JAVA_HOME']) / 'bin') + os.pathsep + env.get('PATH', '')
    subprocess.run(['bash', './mvnw', '-B', '-ntp', '-N', '-f', 'ddd4j-dependencies/pom.xml',
                    'help:effective-pom', '-Doutput=' + str(model.resolve())],
                   cwd=root, env=env, check=True)
    return model


def reactor_sbom(root, output):
    """Resolve every deployable and sample module with Maven, then merge exact releases."""
    modules = []
    boot_consumers = []
    for pom in sorted(root.rglob('pom.xml')):
        if 'target' in pom.parts or '.git' in pom.parts:
            continue
        node = ET.parse(pom).getroot()
        packaging = next((child.text for child in node if child.tag.rsplit('}', 1)[-1] == 'packaging'), 'jar')
        if packaging != 'pom':
            modules.append(pom.parent)
            if any(dep.findtext('{*}groupId') == 'io.ddd4j.boot'
                   for dep in node.findall('./{*}dependencies/{*}dependency')):
                boot_consumers.append(pom)
    if not modules:
        raise ValueError('No non-POM reactor modules to scan')
    for module in modules:
        (module / 'target/weekly-deps.json').unlink(missing_ok=True)

    command = ['bash', './mvnw'] if (root / 'mvnw').is_file() else ['mvn']
    command += ['-B', '-ntp', '-DskipTests', '-Denforcer.skip=true',
                '-Dquarkus.build.skip=true', '-Dcyclonedx.skipNotDeployed=false',
                '-DincludeTestScope=true', '-DincludeProvidedScope=true',
                'org.cyclonedx:cyclonedx-maven-plugin:2.9.3:makeBom',
                '-DoutputFormat=json', '-DoutputName=weekly-deps']
    env = os.environ.copy()
    if env.get('BUILD_JAVA_HOME'):
        env['JAVA_HOME'] = env['BUILD_JAVA_HOME']
        env['PATH'] = str(Path(env['JAVA_HOME']) / 'bin') + os.pathsep + env.get('PATH', '')
    subprocess.run(command, cwd=root, env=env, check=True)

    # Inside this reactor Maven 3 can interpolate the Boot parent's revision into
    # the framework BOM. Resolve Boot consumers against the installed release POMs.
    # dependency:tree fails the build if the graph cannot be collected.
    revision = reactor_revision(root)
    revision_args = ['-Drevision=' + revision] if revision else []
    for pom in boot_consumers:
        subprocess.run(command + ['dependency:tree', '-f', str(pom.resolve())] + revision_args,
                       cwd=root, env=env, check=True)

    # The published-runtime consumers are standalone Maven projects. Include their
    # resolved dependencies and provenance in the same report as the reactor.
    # They resolve the current candidate revision, never a published SNAPSHOT.
    consumers = root / 'ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers'
    for pom in sorted(consumers.glob('*/new/pom.xml')):
        subprocess.run(command + ['-f', str(pom.resolve())] + revision_args, cwd=root, env=env, check=True)

    missing = [str(module.relative_to(root)) for module in modules
               if not (module / 'target/weekly-deps.json').is_file()]
    if missing:
        raise ValueError('CycloneDX omitted reactor modules: ' + ', '.join(missing[:5]))

    components = {}
    dependencies = {}
    origins = {}
    for module in modules:
        data = json.loads((module / 'target/weekly-deps.json').read_text(encoding='utf-8'))
        if data.get('bomFormat') != 'CycloneDX' or not isinstance(data.get('components'), list):
            raise ValueError('Invalid CycloneDX module SBOM: ' + str(module.relative_to(root)))
        for component in data['components']:
            identity = (component.get('group'), component.get('name'), component.get('version'),
                        component.get('purl'))
            if not all(identity):
                raise ValueError('Unversioned CycloneDX component: ' + str(module.relative_to(root)))
            components[identity] = component
            origins.setdefault(component['purl'], set()).add(module.relative_to(root).as_posix())
        for dependency in data.get('dependencies') or []:
            if dependency.get('ref'):
                dependencies[dependency['ref']] = dependency
    if not components:
        raise ValueError('CycloneDX reactor SBOM has no resolved components')
    manifest = output / 'reactor-bom.cdx.json'
    manifest.write_text(json.dumps({
        'bomFormat': 'CycloneDX', 'specVersion': '1.6', 'version': 1,
        'components': [components[key] for key in sorted(components)],
        'dependencies': [dependencies[key] for key in sorted(dependencies)],
    }), encoding='utf-8')
    (output / 'reactor-component-origins.json').write_text(json.dumps({
        purl: sorted(module_paths) for purl, module_paths in sorted(origins.items())
    }, indent=2), encoding='utf-8')
    print(f'CycloneDX resolved {len(modules)} modules and {len(components)} component releases')
    return manifest


def prepare_jdk17_inventories(root, output):
    """扫描导入 BOM 的全部有效管理版本，同时验证实际类路径及兼容边界。"""
    family = output / 'dependency-families'
    env = os.environ.copy()
    if env.get('BUILD_JAVA_HOME'):
        env['JAVA_HOME'] = env['BUILD_JAVA_HOME']
        env['PATH'] = str(Path(env['JAVA_HOME']) / 'bin') + os.pathsep + env.get('PATH', '')
    subprocess.run([sys.executable, str(root / 'scripts/verify_dependency_family_alignment.py'),
                    '--root', str(root), '--output', str(family)], env=env, check=True)
    summary = json.loads((family / 'summary.json').read_text())
    if summary.get('status') != 'PASS' or summary.get('errors') or not summary.get('projects') or summary.get('projects') != summary.get('trees'):
        raise ValueError('Incomplete JDK 17 dependency models or trees')
    targets = []
    for name in ('managed', 'reactor'):
        source = family / (name + '-bom.cdx.json')
        data = json.loads(source.read_text())
        if data.get('bomFormat') != 'CycloneDX' or not data.get('components'):
            raise ValueError('Empty JDK 17 dependency inventory: ' + name)
        target = output / source.name
        if name == 'managed':
            # 有效模型已经展开 import。补回原始声明，包含导入的 BOM 自身。
            direct = create_sbom(root / 'ddd4j-dependencies/pom.xml', '2.0.x')
            keys = {(c['group'], c['name'], c['version']) for c in data['components']}
            data['components'].extend(c for c in direct['components']
                                      if (c['group'], c['name'], c['version']) not in keys)
            target.write_text(json.dumps(data), encoding='utf-8')
        else:
            shutil.copyfile(source, target)
        targets.append(target)
    return tuple(targets)


def scan(root, output, line, threshold, publication=False):
    output.mkdir(parents=True, exist_ok=True)
    line = line.removeprefix('feature/')
    threshold = min(threshold, 0 if line == '3.0.x' else 7)
    if line == '2.0.x':
        manifest, reactor_manifest = prepare_jdk17_inventories(root, output)
    else:
        manifest = output / 'managed-bom.cdx.json'
        with tempfile.TemporaryDirectory(dir=output) as directory:
            model = effective_model(root, Path(directory))
            inventory = create_sbom(root / 'ddd4j-dependencies/pom.xml', line, model)
        manifest.write_text(json.dumps(inventory), encoding='utf-8')
        reactor_manifest = reactor_sbom(root, output)
    reactor_report = output / 'trivy.json'
    bom_report = output / 'managed-bom-trivy.json'
    for report, inventory in ((reactor_report, reactor_manifest), (bom_report, manifest)):
        report.unlink(missing_ok=True)
        subprocess.run(['trivy', 'sbom', '--scanners', 'vuln', '--format', 'json', '--exit-code', '0',
                        '--ignorefile', os.devnull, '--ignore-unfixed=false',
                        '--severity', 'UNKNOWN,LOW,MEDIUM,HIGH,CRITICAL',
                        '--output', str(report), str(inventory)], check=True)
    verify_report(reactor_report, reactor_manifest)
    verify_report(bom_report, manifest)
    reports = (('reactor', reactor_report), ('managed', bom_report))
    path = root / 'config/dependencies/legacy-cve-review.tsv'
    return evaluate_reports(path, line, reports, threshold, publication)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--line', required=True)
    parser.add_argument('--threshold', required=True, type=float)
    parser.add_argument('--publication', action='store_true', help='Apply the shared Verify and Maven publication policy')
    args = parser.parse_args()
    try:
        revision = reactor_revision(args.root)
        line, threshold = release_policy(args.line, args.threshold, revision)
        return scan(args.root.resolve(), args.output.resolve(), line, threshold, args.publication)
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as error:
        print(f'Vulnerability scan failed: {error}', file=sys.stderr)
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
