"""冷缓存依赖目录准备的回归测试，不访问网络。"""
import hashlib
import io
import tempfile
import unittest
import urllib.error
import zipfile
from pathlib import Path
from unittest.mock import MagicMock, call, patch

from bootstrap_dependency_catalog import artifact_path, downloader, remote_url, verified_download


def jar_bytes():
    output = io.BytesIO()
    with zipfile.ZipFile(output, 'w') as archive:
        archive.writestr('sample/Value.class', b'\xca\xfe\xba\xbe\x00\x00\x00\x34')
    return output.getvalue()


class BootstrapDependencyCatalogTest(unittest.TestCase):
    def test_retry_after_blocks_sibling_requests_but_not_another_origin(self):
        from bootstrap_dependency_catalog import OriginBackoff
        now = [100.0]
        waits = []
        def advance(seconds):
            waits.append(seconds)
            now[0] += seconds
        gate = OriginBackoff(clock=lambda: now[0], sleep=advance)
        url = 'https://repo.example/a.jar'
        gate.defer(url, '11', 1)
        gate.defer(url, '2', 1)
        gate.wait('https://mirror.example/b.jar')
        self.assertEqual([], waits)
        gate.wait('https://repo.example/b.jar.sha256')
        self.assertEqual([11], waits)
        gate.wait(url)
        self.assertEqual([11], waits)

    def test_retry_after_dates_and_limits(self):
        from bootstrap_dependency_catalog import retry_delay
        self.assertEqual(12, retry_delay('Thu, 01 Jan 1970 00:00:12 GMT', 1, 0))
        self.assertEqual(4, retry_delay('bad-date', 4, 0))
        self.assertEqual(4, retry_delay('-5', 4, 0))
        self.assertEqual(4, retry_delay(None, 4, 0))

    def test_429_recovers_jar_and_digest_without_downgrade(self):
        url = 'https://repo.example/a.jar'
        data = jar_bytes()
        with tempfile.TemporaryDirectory() as directory, patch('bootstrap_dependency_catalog.urllib.request.build_opener') as opener, patch('bootstrap_dependency_catalog.OriginBackoff.wait'):
            ok = MagicMock()
            ok.__enter__.return_value.read.side_effect = [data, hashlib.sha256(data).hexdigest().encode()]
            limited = urllib.error.HTTPError(url, 429, 'rate limited', {'Retry-After': '1'}, None)
            opener.return_value.open.side_effect = [limited, ok, limited, ok]
            target = Path(directory) / 'a.jar'
            result = verified_download(url, target, downloader([], Path(directory) / 'none'))
            self.assertEqual('sha256', result['remoteChecksum'])
            self.assertEqual(data, target.read_bytes())
            self.assertEqual([call(url, timeout=30)] * 2 + [call(url + '.sha256', timeout=30)] * 2,
                             opener.return_value.open.call_args_list)

    def test_429_exhaustion_never_falls_back_to_sha1(self):
        url = 'https://repo.example/a.jar'
        limited = urllib.error.HTTPError(url, 429, 'rate limited', {}, None)
        with tempfile.TemporaryDirectory() as directory, patch('bootstrap_dependency_catalog.urllib.request.build_opener') as opener, patch('bootstrap_dependency_catalog.OriginBackoff.wait'):
            response = MagicMock()
            response.__enter__.return_value.read.return_value = jar_bytes()
            opener.return_value.open.side_effect = [response] + [limited] * 6
            target = Path(directory) / 'a.jar'
            target.write_bytes(b'previous')
            with self.assertRaises(urllib.error.HTTPError):
                verified_download(url, target, downloader([], Path(directory) / 'none'))
            self.assertEqual(5, opener.return_value.open.call_count)
            self.assertEqual(b'previous', target.read_bytes())

    def test_excessive_retry_after_does_not_sleep_or_retry_early(self):
        url = 'https://repo.example/a.jar'
        limited = urllib.error.HTTPError(url, 429, 'rate limited', {'Retry-After': '3600'}, None)
        with tempfile.TemporaryDirectory() as directory, patch('bootstrap_dependency_catalog.urllib.request.build_opener') as opener, patch('time.sleep') as sleep:
            opener.return_value.open.side_effect = limited
            fetch = downloader([], Path(directory) / 'none')
            with self.assertRaises(urllib.error.HTTPError):
                fetch(url)
            with self.assertRaises(urllib.error.HTTPError):
                fetch(url + '.sha256')
            self.assertEqual(1, opener.return_value.open.call_count)
            sleep.assert_not_called()

    def test_catalog_recovers_after_connect_and_read_timeouts(self):
        url = 'https://repo.example/test/maven-metadata.xml'
        with tempfile.TemporaryDirectory() as directory, \
                patch('bootstrap_dependency_catalog.urllib.request.build_opener') as opener, \
                patch('time.sleep') as sleep:
            fetch = downloader([], Path(directory) / 'absent-settings.xml')
            response = MagicMock()
            response.__enter__.return_value.read.side_effect = [TimeoutError(), b'<metadata/>']
            opener.return_value.open.side_effect = [
                urllib.error.URLError(TimeoutError()), response, response]
            self.assertEqual(fetch(url), b'<metadata/>')
            self.assertEqual(opener.return_value.open.call_args_list, [call(url, timeout=30)] * 3)
            self.assertEqual(sleep.call_args_list, [call(1), call(2)])
            self.assertEqual(response.__exit__.call_count, 2)

    def test_catalog_timeout_is_bounded_and_never_replaces_an_artifact(self):
        with tempfile.TemporaryDirectory() as directory, \
                patch('bootstrap_dependency_catalog.urllib.request.build_opener') as opener, \
                patch('time.sleep') as sleep:
            target = Path(directory) / 'demo.jar'
            target.write_bytes(b'previous')
            opener.return_value.open.side_effect = TimeoutError()
            fetch = downloader([], Path(directory) / 'absent-settings.xml')
            with self.assertRaises(TimeoutError):
                verified_download('https://repo.example/demo.jar', target, fetch)
            self.assertEqual(opener.return_value.open.call_count, 3)
            self.assertEqual(sleep.call_count, 2)
            self.assertEqual(target.read_bytes(), b'previous')

    def test_catalog_does_not_retry_permanent_errors_or_accept_wrong_checksum(self):
        url = 'https://repo.example/test.jar'
        with tempfile.TemporaryDirectory() as directory, \
                patch('bootstrap_dependency_catalog.urllib.request.build_opener') as opener, \
                patch('time.sleep') as sleep:
            fetch = downloader([], Path(directory) / 'absent-settings.xml')
            for error in (urllib.error.HTTPError(url, 404, 'missing', {}, None),
                          urllib.error.HTTPError(url, 403, 'denied', {}, None),
                          urllib.error.URLError('not a timeout')):
                with self.subTest(error=error):
                    opener.return_value.open.reset_mock()
                    opener.return_value.open.side_effect = error
                    with self.assertRaises(urllib.error.URLError) as caught:
                        fetch(url)
                    self.assertIs(caught.exception, error)
                    self.assertEqual(opener.return_value.open.call_count, 1)
            sleep.assert_not_called()
            target = Path(directory) / 'test.jar'
            response = MagicMock()
            response.__enter__.return_value.read.side_effect = [jar_bytes(), b'0' * 64]
            opener.return_value.open.side_effect = [TimeoutError(), response, response]
            with self.assertRaisesRegex(ValueError, 'checksum mismatch'):
                verified_download(url, target, fetch)
            self.assertFalse(target.exists())
            sleep.assert_called_once_with(1)

    def test_relocation_requires_managed_target_and_verified_poms_and_jar(self):
        from bootstrap_dependency_catalog import download_relocation
        source = ('old.group', 'demo', '1', '')
        target = ('new.group', 'demo', 'jar', '')
        managed = {target: {'version': '1'}}
        responses = {}

        def add(name, data):
            responses[name] = data
            responses[name + '.sha256'] = hashlib.sha256(data).hexdigest().encode()

        pom = '<project><groupId>{}</groupId><artifactId>demo</artifactId><version>1</version>{}</project>'
        move = ('<packaging>pom</packaging><distributionManagement><relocation>'
                '<groupId>new.group</groupId></relocation></distributionManagement>')
        add('https://repo/old/group/demo/1/demo-1.pom', pom.format('old.group', move).encode())
        add('https://repo/new/group/demo/1/demo-1.pom', pom.format('new.group', '').encode())
        jar_url = 'https://repo/new/group/demo/1/demo-1.jar'
        add(jar_url, jar_bytes())
        with tempfile.TemporaryDirectory() as directory:
            cache = Path(directory)
            with self.assertRaises(ValueError):
                download_relocation('https://repo', source, cache, [{}], responses.__getitem__)
            download_relocation('https://repo', source, cache, [managed], responses.__getitem__)
            self.assertFalse((cache / artifact_path(*source)).exists())
            self.assertEqual(responses[jar_url], (cache / 'new/group/demo/1/demo-1.jar').read_bytes())
            responses[jar_url + '.sha256'] = b'0' * 64
            with self.assertRaisesRegex(ValueError, 'checksum'):
                download_relocation('https://repo', source, cache, [managed], responses.__getitem__)

    def test_verified_download_writes_exact_coordinate(self):
        data = jar_bytes()
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / artifact_path('example', 'library', '1')
            responses = {'https://repo/library.jar': data,
                         'https://repo/library.jar.sha256': hashlib.sha256(data).hexdigest().encode()}
            verified_download('https://repo/library.jar', target, responses.__getitem__)
            self.assertEqual(data, target.read_bytes())

    def test_wrong_checksum_does_not_publish_cache_entry(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'library.jar'
            responses = {'https://repo/library.jar': jar_bytes(),
                         'https://repo/library.jar.sha256': b'0' * 64}
            with self.assertRaisesRegex(ValueError, 'checksum'):
                verified_download('https://repo/library.jar', target, responses.__getitem__)
            self.assertFalse(target.exists())

    def test_matching_checksum_cannot_accept_corrupt_jar(self):
        data = b'not a jar'
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'library.jar'
            responses = {'https://repo/library.jar': data,
                         'https://repo/library.jar.sha256': hashlib.sha256(data).hexdigest().encode()}
            with self.assertRaises(zipfile.BadZipFile):
                verified_download('https://repo/library.jar', target, responses.__getitem__)
            self.assertFalse(target.exists())

    def test_missing_remote_checksum_is_a_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'library.jar'
            responses = {'https://repo/library.jar': jar_bytes()}
            with self.assertRaisesRegex(ValueError, 'checksum'):
                verified_download('https://repo/library.jar', target, responses.__getitem__)
            self.assertFalse(target.exists())

    def test_classifier_is_part_of_exact_cache_identity(self):
        self.assertEqual(Path('example/library/1/library-1-tests.jar'),
                         artifact_path('example', 'library', '1', 'tests'))

    def test_sha1_fallback_still_verifies_actual_bytes(self):
        data = jar_bytes()
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'library.jar'
            responses = {'https://repo/library.jar': data,
                         'https://repo/library.jar.sha1': hashlib.sha1(data).hexdigest().encode()}
            evidence = verified_download('https://repo/library.jar', target, responses.__getitem__)
            self.assertEqual('sha1', evidence['remoteChecksum'])
            self.assertEqual(data, target.read_bytes())

    def test_snapshot_metadata_resolves_exact_classifier(self):
        metadata = b'''<metadata><versioning><snapshotVersions>
        <snapshotVersion><extension>jar</extension><classifier>tests</classifier>
        <value>1-20261014.010000-2</value></snapshotVersion>
        <snapshotVersion><extension>jar</extension><value>1-20261014.010000-1</value></snapshotVersion>
        </snapshotVersions></versioning></metadata>'''
        self.assertEqual('https://repo/example/library/1-SNAPSHOT/library-1-20261014.010000-2-tests.jar',
                         remote_url({'url': 'https://repo'}, 'example', 'library', '1-SNAPSHOT',
                                    'tests', lambda _: metadata))

    def test_snapshot_metadata_cannot_switch_version_line(self):
        metadata = b'''<metadata><versioning><snapshotVersions>
        <snapshotVersion><extension>jar</extension><value>2-20261014.010000-1</value></snapshotVersion>
        </snapshotVersions></versioning></metadata>'''
        with self.assertRaisesRegex(ValueError, 'version'):
            remote_url({'url': 'https://repo'}, 'example', 'library', '1-SNAPSHOT',
                       '', lambda _: metadata)

    def test_path_traversal_coordinates_are_rejected(self):
        for coordinate in [('example', '../other', '1'), ('..', 'library', '1'),
                           ('example', 'library', '../1')]:
            with self.assertRaises(ValueError):
                artifact_path(*coordinate)


if __name__ == '__main__':
    unittest.main()
