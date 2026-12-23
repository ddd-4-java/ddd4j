"""下载严格依赖检查所缺的精确 JAR，不替代版本及字节码门禁。"""
import argparse
import concurrent.futures
import hashlib
import io
import json
import os
import random
import re
import tempfile
import threading
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from email.utils import parsedate_to_datetime
from pathlib import Path
from urllib.parse import urlsplit

from verify_dependency_alignment import dependencies, published_pom, relocated_group_jar, verify

MAX_DOWNLOAD_BYTES = 256 * 1024 * 1024


def safe_component(value):
    if not re.fullmatch(r'[A-Za-z0-9_+.-]+', value) or value in ('.', '..'):
        raise ValueError('invalid artifact coordinate')
    return value


def artifact_path(group, artifact, version, classifier=''):
    parts = [safe_component(part) for part in group.split('.')]
    if any(not part for part in parts):
        raise ValueError('invalid artifact group')
    artifact, version = safe_component(artifact), safe_component(version)
    suffix = '-' + safe_component(classifier) if classifier else ''
    return Path(*parts) / artifact / version / (artifact + '-' + version + suffix + '.jar')


def verified_download(url, destination, fetch, expected=None):
    data = fetch(url)
    if len(data) > MAX_DOWNLOAD_BYTES:
        raise ValueError('artifact exceeds download limit')
    if expected and hashlib.sha256(data).hexdigest() != expected:
        raise ValueError('frozen Central checksum mismatch')
    checksum = None
    for algorithm in ('sha256', 'sha1'):
        try:
            value = fetch(url + '.' + algorithm).decode('ascii').strip().split()[0]
        except urllib.error.HTTPError as error:
            if error.code != 404:
                raise
            error.close()
            continue
        except (OSError, KeyError, IndexError, UnicodeError):
            continue
        expected_length = 64 if algorithm == 'sha256' else 40
        if not re.fullmatch('[0-9a-fA-F]{' + str(expected_length) + '}', value):
            raise ValueError('invalid remote checksum')
        if hashlib.new(algorithm, data).hexdigest().lower() != value.lower():
            raise ValueError('artifact checksum mismatch')
        checksum = algorithm
        break
    if checksum is None:
        raise ValueError('remote checksum missing')
    if destination.suffix == '.pom':
        ET.fromstring(data)
    else:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            if archive.testzip() is not None:
                raise ValueError('corrupt JAR entry')
    atomic_write(destination, data)
    return {'sha256': hashlib.sha256(data).hexdigest(), 'remoteChecksum': checksum,
            'bytes': len(data)}


def atomic_write(destination, data):
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(dir=destination.parent, delete=False) as output:
            temporary = Path(output.name)
            output.write(data)
        os.replace(temporary, destination)
    finally:
        if temporary is not None and temporary.exists():
            temporary.unlink()


def repositories(effective_paths):
    result = []
    for path in effective_paths:
        root = ET.parse(path).getroot()
        namespace = {'m': root.tag.split('}')[0][1:]}
        for repository in root.findall('m:repositories/m:repository', namespace):
            url = (repository.findtext('m:url', namespaces=namespace) or '').rstrip('/')
            parsed = urlsplit(url)
            if parsed.scheme != 'https' or parsed.username or parsed.password:
                continue
            item = {'id': repository.findtext('m:id', namespaces=namespace), 'url': url,
                    'snapshots': repository.findtext('m:snapshots/m:enabled', default='true', namespaces=namespace) != 'false',
                    'releases': repository.findtext('m:releases/m:enabled', default='true', namespaces=namespace) != 'false'}
            if item not in result:
                result.append(item)
    if not any(item['url'] == 'https://repo.maven.apache.org/maven2' for item in result):
        result.append({'id': 'central', 'url': 'https://repo.maven.apache.org/maven2',
                       'snapshots': False, 'releases': True})
    return result


def retry_delay(value, fallback, now):
    """解析 Retry-After 秒数或 HTTP 日期，不允许恶意或过期值触发忙循环。"""
    value = (value or '').strip()
    if re.fullmatch('[0-9]+', value):
        digits = value.lstrip('0') or '0'
        return max(fallback, int(digits) if len(digits) < 10 else float('inf'))
    try:
        when = parsedate_to_datetime(value)
        if when.tzinfo is not None:
            return max(fallback, when.timestamp() - now)
    except (ValueError, TypeError, OverflowError, OSError):
        pass
    return fallback


class OriginBackoff:
    """共享同一来源的冷却截止时间。锁只保护时钟状态，等待不占用其他来源。"""

    def __init__(self, clock=time.monotonic, sleep=None):
        self.clock = clock
        self.sleep = sleep or time.sleep
        self.lock = threading.Lock()
        self.until = {}

    def defer(self, url, header, fallback):
        origin = urlsplit(url).netloc.lower()
        deadline = self.clock() + retry_delay(header, fallback, time.time())
        with self.lock:
            self.until[origin] = max(deadline, self.until.get(origin, 0))

    def wait(self, url, budget=90):
        origin = urlsplit(url).netloc.lower()
        end = self.clock() + budget
        while True:
            with self.lock:
                deadline = self.until.get(origin, 0)
            remaining = deadline - self.clock()
            if remaining <= 0:
                return
            if deadline > end:
                error = urllib.error.HTTPError(url, 429, 'repository cooldown exceeds budget', {}, None)
                error.close()
                raise error
            self.sleep(remaining)


def cached_release(cache, destination, expected):
    """仅接受已冻结的 Central JAR。缓存元数据和 Maven 本地仓库均不充当校验证据。"""
    if not cache or not expected:
        return None
    path = cache / expected
    if path.is_symlink() or not path.is_file() or path.stat().st_size > MAX_DOWNLOAD_BYTES:
        return None
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != expected:
        return None
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        if archive.testzip() is not None:
            raise ValueError('corrupt cached JAR')
    atomic_write(destination, data)
    return {'sha256': expected, 'bytes': len(data), 'verifiedBy': 'frozen-central-sha256'}


def downloader(repository_list, settings):
    credentials = {}
    if settings.exists():
        root = ET.parse(settings).getroot()
        for element in root.iter():
            element.tag = element.tag.rsplit('}', 1)[-1]
        for server in root.findall('servers/server'):
            credentials[server.findtext('id')] = (server.findtext('username'), server.findtext('password'))
    manager = urllib.request.HTTPPasswordMgrWithDefaultRealm()
    for repository in repository_list:
        if repository['id'] in credentials:
            username, password = credentials[repository['id']]
            if username and password:
                manager.add_password(None, repository['url'], username, password)

    def fetch_once(url):
        # 每次请求持有独立 opener，避免并行认证处理器共享请求状态。
        opener = urllib.request.build_opener(urllib.request.HTTPBasicAuthHandler(manager))
        with opener.open(url, timeout=30) as response:
            data = response.read(MAX_DOWNLOAD_BYTES + 1)
        if len(data) > MAX_DOWNLOAD_BYTES:
            raise ValueError('artifact exceeds download limit')
        return data

    cooldown = OriginBackoff()

    def fetch(url):
        # 元数据、构件和校验文件使用相同的来源冷却规则，保留原超时重试上限。
        for attempt in range(4):
            cooldown.wait(url)
            try:
                return fetch_once(url)
            except urllib.error.HTTPError as error:
                if error.code != 429:
                    raise
                delay = 2 ** (attempt + 1) + random.uniform(0, 1)
                cooldown.defer(url, (error.headers or {}).get('Retry-After'), delay)
                print(f'catalog HTTP 429: shared cooldown, attempt {attempt + 1}/4', flush=True)
                error.close()
                if attempt == 3:
                    raise
            except (TimeoutError, urllib.error.URLError) as error:
                if attempt >= 2 or not isinstance(getattr(error, 'reason', error), TimeoutError):
                    raise
                time.sleep(attempt + 1)

    return fetch


def remote_url(repository, group, artifact, version, classifier, fetch):
    relative = artifact_path(group, artifact, version, classifier)
    prefix = repository['url'] + '/' + relative.parent.as_posix() + '/'
    remote_version = version
    if version.endswith('-SNAPSHOT'):
        metadata = ET.fromstring(fetch(prefix + 'maven-metadata.xml'))
        remote_version = next((entry.findtext('value') for entry in metadata.findall('./versioning/snapshotVersions/snapshotVersion')
                               if entry.findtext('extension') == 'jar' and (entry.findtext('classifier') or '') == classifier), None)
        if not remote_version:
            raise ValueError('snapshot JAR metadata missing')
        safe_component(remote_version)
        base_version = re.escape(version[:-len('-SNAPSHOT')])
        if not re.fullmatch(base_version + r'-(?:SNAPSHOT|\d{8}\.\d{6}-\d+)', remote_version):
            raise ValueError('snapshot metadata version does not match requested coordinate')
    return prefix + artifact + '-' + remote_version + ('-' + classifier if classifier else '') + '.jar'


def download_relocation(base, coordinate, cache, models, fetch):
    """冷缓存下核验仅迁移 group 的发布 POM，并按新坐标存放真实 JAR。"""
    group, artifact, version, classifier = coordinate
    if classifier or version.endswith('-SNAPSHOT'):
        raise ValueError('relocation requires an unclassified release')
    key = (group, artifact, 'jar', '')
    source = artifact_path(*coordinate).with_suffix('.pom')
    with tempfile.TemporaryDirectory(dir=cache) as directory:
        stage = Path(directory)

        def retrieve(relative):
            return verified_download(base + '/' + relative.as_posix(), stage / relative, fetch)

        source_proof = retrieve(source)
        parsed = published_pom(stage / source, group, artifact, version, 'pom')
        if not parsed:
            raise ValueError('invalid source POM')
        project, ns = parsed
        target = (project.findtext(ns + 'distributionManagement/' + ns + 'relocation/' + ns + 'groupId') or '').strip()
        target_key = (target, artifact, 'jar', '')
        if not target or target == group or not all(
                model.get(target_key, {}).get('version') == version for model in models):
            raise ValueError('unmanaged relocation')
        jar = artifact_path(target, artifact, version)
        target_proof = retrieve(jar.with_suffix('.pom'))
        jar_proof = retrieve(jar)
        if not models or relocated_group_jar(key, version, models[0], stage, None) != stage / jar:
            raise ValueError('invalid relocation chain')
        for relative in (jar, jar.with_suffix('.pom'), source):
            (cache / relative).parent.mkdir(parents=True, exist_ok=True)
            os.replace(stage / relative, cache / relative)
        return {**jar_proof, 'targetGroup': target, 'sourcePom': source_proof, 'targetPom': target_proof}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--roots', nargs=3, required=True, type=Path)
    parser.add_argument('--effective', nargs=3, required=True, type=Path)
    parser.add_argument('--policy', required=True, type=Path)
    parser.add_argument('--repository', type=Path, default=Path.home() / '.m2/repository')
    parser.add_argument('--settings', type=Path, default=Path.home() / '.m2/settings.xml')
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--workers', type=int, choices=range(1, 5), default=4)
    args = parser.parse_args()
    policy = json.loads(args.policy.read_text())
    _, _, rows = verify(args.roots, args.effective, policy, args.repository, None, False)
    args.repository.mkdir(parents=True, exist_ok=True)
    effective = {jdk: dependencies(path) for jdk, path in zip((8, 17, 21), args.effective)}
    pending = {}
    for coordinate, jdk, version, status, _, _ in rows:
        if status != 'unverified-artifact':
            continue
        parts = coordinate.split(':')
        group, artifact = parts[:2]
        classifier = parts[3] if len(parts) == 4 else ''
        artifact_path(group, artifact, version, classifier)
        pending.setdefault((group, artifact, version, classifier), []).append(effective[int(jdk)])
    repository_list = repositories(args.effective)
    fetch = downloader(repository_list, args.settings)

    cache_dir = os.environ.get('DDD4J_CENTRAL_CACHE')
    cache = Path(cache_dir) if cache_dir else None
    lock = Path(__file__).resolve().parents[1] / 'config/dependencies/central-jars.json'
    pins = json.loads(lock.read_text())
    if not pins or not all(re.fullmatch(r'[a-f0-9]{64}', digest) for digest in pins.values()):
        raise ValueError('invalid Central cache manifest')

    def prepare(coordinate):
        group, artifact, version, classifier = coordinate
        destination = args.repository / artifact_path(*coordinate)
        errors = []
        candidates = repository_list
        expected = None
        if not version.endswith('-SNAPSHOT') and group != 'io.github.easy4j':
            expected = pins.get(':'.join(coordinate))
            hit = cached_release(cache, destination, expected)
            if hit:
                return {'coordinate': ':'.join(coordinate), 'status': 'CACHED',
                        'repositoryId': 'central', **hit}
            # 公共 release 优先官方 Central，避免对每个公共 JAR 先请求私服。
            # 不存在时仍逐一尝试模型声明的仓库；私有快照保留原仓库顺序。
            candidates = sorted(repository_list, key=lambda item: item['url'] != 'https://repo.maven.apache.org/maven2')
        for repository in candidates:
            if not repository['snapshots' if version.endswith('-SNAPSHOT') else 'releases']:
                continue
            try:
                url = remote_url(repository, *coordinate, fetch)
                try:
                    evidence = verified_download(url, destination, fetch, expected)
                    if cache and expected and repository['url'] == 'https://repo.maven.apache.org/maven2':
                        atomic_write(cache / expected, destination.read_bytes())
                except urllib.error.HTTPError as error:
                    if error.code != 404 or expected or classifier or version.endswith('-SNAPSHOT'):
                        raise
                    evidence = download_relocation(repository['url'], coordinate, args.repository,
                                                   pending[coordinate], fetch)
                return {'coordinate': ':'.join(coordinate), 'status': 'DOWNLOADED',
                        'repositoryId': repository['id'], **evidence}
            except (OSError, ValueError, ET.ParseError, zipfile.BadZipFile) as error:
                errors.append({'repositoryId': repository['id'], 'errorType': type(error).__name__,
                               'httpStatus': getattr(error, 'code', None)})
        return {'coordinate': ':'.join(coordinate), 'status': 'FAILED', 'errors': errors}

    args.output.mkdir(parents=True, exist_ok=True)
    evidence = []
    (args.output / 'downloads.json').write_text('[]\n')
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as executor:
        for row in executor.map(prepare, sorted(pending)):
            evidence.append(row)
            if row['status'] == 'FAILED':
                print('catalog download FAILED: ' + row['coordinate'], flush=True)
            elif len(evidence) % 50 == 0:
                print('catalog downloads: ' + str(len(evidence)) + '/' + str(len(pending)), flush=True)
            if len(evidence) % 25 == 0:
                (args.output / 'downloads.json').write_text(json.dumps(evidence, indent=2) + '\n')
    (args.output / 'downloads.json').write_text(json.dumps(evidence, indent=2) + '\n')
    failed = sum(row['status'] == 'FAILED' for row in evidence)
    print('catalog preparation: ' + str(len(evidence)) + ' downloads, ' + str(failed) + ' failures')
    return 1 if failed else 0


if __name__ == '__main__':
    raise SystemExit(main())
