import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

path = Path(__file__).parents[1] / 'scan_vulnerabilities.py'
spec = importlib.util.spec_from_file_location('scanner', path)
scanner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(scanner)


class ScannerTests(unittest.TestCase):
    def test_boot_consumer_resolves_installed_parent_before_scanning(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'pom.xml').write_text('<project><packaging>pom</packaging></project>')
            sample = root / 'spring'
            sample.mkdir()
            (sample / 'pom.xml').write_text('<project><dependencies><dependency>'
                                            '<groupId>io.ddd4j.boot</groupId><artifactId>adapter</artifactId>'
                                            '</dependency></dependencies></project>')
            output = root / 'reports'
            output.mkdir()
            purl = 'pkg:maven/io.ddd4j.boot/adapter@2.7'
            def execute(command, **kwargs):
                target = sample / 'target/weekly-deps.json'
                target.parent.mkdir(exist_ok=True)
                components = []
                if '-f' in command:
                    self.assertEqual(Path(command[command.index('-f') + 1]), (sample / 'pom.xml').resolve())
                    self.assertIn('dependency:tree', command)
                    components.append({'group': 'io.ddd4j.boot', 'name': 'adapter', 'version': '2.7', 'purl': purl})
                target.write_text(json.dumps({'bomFormat': 'CycloneDX', 'components': components}))

            with patch.object(scanner.subprocess, 'run', side_effect=execute):
                scanner.reactor_sbom(root, output)
            origins = json.loads((output / 'reactor-component-origins.json').read_text())
            self.assertEqual(origins[purl], ['spring'])

    def test_scans_standalone_runtime_consumer_and_keeps_its_dependency_origin(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'pom.xml').write_text('<project><packaging>pom</packaging></project>')
            consumer = root / 'ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/vertx/new'
            consumer.mkdir(parents=True)
            (consumer / 'pom.xml').write_text('<project/>')
            output = root / 'reports'
            output.mkdir()
            purl = 'pkg:maven/example/fixture-only@1'

            def execute(command, **kwargs):
                if '-f' in command:
                    self.assertEqual(Path(command[command.index('-f') + 1]), (consumer / 'pom.xml').resolve())
                    target = consumer / 'target/weekly-deps.json'
                    target.parent.mkdir()
                    target.write_text(json.dumps({'bomFormat': 'CycloneDX', 'components': [
                        {'group': 'example', 'name': 'fixture-only', 'version': '1', 'purl': purl}]}))

            with patch.object(scanner.subprocess, 'run', side_effect=execute):
                scanner.reactor_sbom(root, output)
            origins = json.loads((output / 'reactor-component-origins.json').read_text())
            self.assertEqual(origins[purl], [consumer.relative_to(root).as_posix()])

    def test_jdk17_scan_uses_complete_effective_catalog(self):
        self.assertTrue(hasattr(scanner, 'prepare_jdk17_inventories'))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            output = root / 'reports'
            output.mkdir()
            manifests = []
            for scope in ('managed', 'reactor'):
                path = output / (scope + '-bom.cdx.json')
                component = {'group': 'imported', 'name': scope, 'version': '1',
                             'purl': 'pkg:maven/imported/' + scope + '@1'}
                path.write_text(json.dumps({'components': [component]}))
                manifests.append(path)

            def execute(command, **kwargs):
                report = Path(command[command.index('--output') + 1])
                component = json.loads(Path(command[-1]).read_text())['components'][0]
                report.write_text(json.dumps({'Results': [{'Target': command[-1],
                    'Packages': [{'Identifier': {'PURL': component['purl']}}]}]}))

            with patch.object(scanner, 'prepare_jdk17_inventories', return_value=tuple(manifests)) as prepare, \
                    patch.object(scanner, 'create_sbom') as legacy, \
                    patch.object(scanner.subprocess, 'run', side_effect=execute):
                self.assertEqual(0, scanner.scan(root, output, 'feature/2.0.x', 7))
                prepare.assert_called_once_with(root, output)
                legacy.assert_not_called()

    def test_reactor_sbom_records_exact_component_module_origins(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / 'project'
            root.mkdir()
            (root / 'pom.xml').write_text('<project><packaging>pom</packaging></project>')
            modules = [root / 'alpha', root / 'beta']
            for module in modules:
                module.mkdir()
                (module / 'pom.xml').write_text('<project><packaging>jar</packaging></project>')
            output = Path(directory) / 'reports'
            output.mkdir()

            def execute(command, **kwargs):
                for module in modules:
                    target = module / 'target/weekly-deps.json'
                    target.parent.mkdir()
                    target.write_text(json.dumps({'bomFormat': 'CycloneDX', 'components': [
                        {'group': 'example', 'name': 'shared', 'version': '1',
                         'purl': 'pkg:maven/example/shared@1'},
                        {'group': 'example', 'name': module.name, 'version': '1',
                         'purl': 'pkg:maven/example/' + module.name + '@1'}]}))

            with patch.object(scanner.subprocess, 'run', side_effect=execute):
                scanner.reactor_sbom(root, output)
            origins = json.loads((output / 'reactor-component-origins.json').read_text())
            self.assertEqual(origins['pkg:maven/example/shared@1'], ['alpha', 'beta'])
            self.assertEqual(origins['pkg:maven/example/alpha@1'], ['alpha'])
            self.assertEqual(origins['pkg:maven/example/beta@1'], ['beta'])

    def test_maven4_pom_modules_are_not_treated_as_deployable_jars(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / 'project'
            root.mkdir()
            (root / 'pom.xml').write_text('<project xmlns="http://maven.apache.org/POM/4.1.0"><packaging>pom</packaging></project>')
            bom = root / 'ddd4j-bom'
            bom.mkdir()
            (bom / 'pom.xml').write_text('<project xmlns="http://maven.apache.org/POM/4.1.0"><packaging>pom</packaging></project>')
            module = root / 'core'
            module.mkdir()
            (module / 'pom.xml').write_text('<project xmlns="http://maven.apache.org/POM/4.1.0"><packaging>jar</packaging></project>')
            output = Path(directory) / 'reports'
            output.mkdir()

            def execute(command, **kwargs):
                target = module / 'target/weekly-deps.json'
                target.parent.mkdir()
                target.write_text(json.dumps({'bomFormat': 'CycloneDX', 'components': [
                    {'group': 'example', 'name': 'resolved', 'version': '1',
                     'purl': 'pkg:maven/example/resolved@1'}]}))

            with patch.object(scanner.subprocess, 'run', side_effect=execute):
                manifest = scanner.reactor_sbom(root, output)
            self.assertEqual(len(json.loads(manifest.read_text())['components']), 1)

    def test_cvss_threshold_and_unknown_scores_fail_closed(self):
        self.assertEqual(scanner.vulnerability_score({'CVSS': {'nvd': {'V3Score': 8.1}}}), 8.1)
        self.assertEqual(scanner.vulnerability_score({'Severity': 'HIGH'}), 7.0)
        self.assertEqual(scanner.vulnerability_score({'CVSS': {'nvd': {'V3Score': 0}},
                                                     'Severity': 'HIGH'}), 7.0)
        self.assertEqual(scanner.vulnerability_score({}), 10.0)

    def test_reports_cover_every_reactor_module_and_managed_release(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / 'project'
            (root / 'ddd4j-dependencies').mkdir(parents=True)
            (root / 'pom.xml').write_text('<project xmlns="http://maven.apache.org/POM/4.0.0"><packaging>pom</packaging></project>')
            module = root / 'module'
            module.mkdir()
            (module / 'pom.xml').write_text('<project xmlns="http://maven.apache.org/POM/4.0.0"><packaging>jar</packaging></project>')
            output = Path(directory) / 'reports'
            components = [
                {'group': 'example', 'name': 'pinned', 'version': '1'},
                {'group': 'example', 'name': 'excluded', 'version': '2'},
            ]
            packages = [
                {'Name': row['name'], 'Identifier': {'PURL':
                 f"pkg:maven/{row['group']}/{row['name']}@{row['version']}"}}
                for row in components
            ]

            def execute(command, **kwargs):
                if 'makeBom' in ' '.join(command):
                    bom = module / 'target' / 'weekly-deps.json'
                    bom.parent.mkdir()
                    bom.write_text(json.dumps({'bomFormat': 'CycloneDX', 'specVersion': '1.6',
                                               'components': [{'group': 'example', 'name': 'resolved',
                                                               'version': '3', 'purl': 'pkg:maven/example/resolved@3'}]}))
                    return
                report = Path(command[command.index('--output') + 1])
                if 'reactor-bom.cdx.json' in command[-1]:
                    data = {'Results': [{'Target': 'reactor-bom.cdx.json',
                                         'Packages': [{'Identifier': {'PURL': 'pkg:maven/example/resolved@3'}}]}]}
                else:
                    data = {'Results': [{'Target': 'managed-bom.cdx.json', 'Packages': packages}]}
                report.write_text(json.dumps(data))

            with patch.object(scanner, 'effective_model', return_value=root / 'effective.xml'), \
                    patch.object(scanner, 'create_sbom', return_value={'components': components}), \
                    patch.object(scanner.subprocess, 'run', side_effect=execute) as run:
                self.assertEqual(scanner.scan(root, output, 'feature/1.0.x', 7), 0)
            self.assertEqual(run.call_count, 3)
            self.assertEqual(len(json.loads((output / 'managed-bom.cdx.json').read_text())['components']), 2)
            self.assertTrue((output / 'reactor-bom.cdx.json').is_file())
            self.assertFalse(any(call.args[0][1] == 'fs' for call in run.call_args_list))

    def test_missing_reactor_module_sbom_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / 'project'
            (root / 'ddd4j-dependencies').mkdir(parents=True)
            (root / 'pom.xml').write_text('<project xmlns="http://maven.apache.org/POM/4.0.0"><packaging>pom</packaging></project>')
            module = root / 'module'
            module.mkdir()
            (module / 'pom.xml').write_text('<project xmlns="http://maven.apache.org/POM/4.0.0"><packaging>jar</packaging></project>')
            stale = module / 'target' / 'weekly-deps.json'
            stale.parent.mkdir()
            stale.write_text(json.dumps({'bomFormat': 'CycloneDX', 'components': [
                {'group': 'example', 'name': 'stale', 'version': '1',
                 'purl': 'pkg:maven/example/stale@1'}]}))
            output = Path(directory) / 'reports'

            def execute(command, **kwargs):
                report = Path(command[command.index('--output') + 1])
                report.write_text(json.dumps({'Results': [{'Target': 'pom.xml', 'Packages': []}]}))

            with patch.object(scanner, 'effective_model', return_value=root / 'effective.xml'), \
                    patch.object(scanner, 'create_sbom', return_value={'components': [{'name': 'a'}]}), \
                    patch.object(scanner.subprocess, 'run', side_effect=execute) as run:
                with self.assertRaises(ValueError):
                    scanner.scan(root, output, 'feature/1.0.x', 7)
            self.assertFalse(stale.exists())
            self.assertEqual(run.call_count, 1)


if __name__ == '__main__':
    unittest.main()
