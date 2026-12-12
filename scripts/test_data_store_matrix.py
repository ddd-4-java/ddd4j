"""验证业务、事件、消息存储可独立选用同一组五种技术。"""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'ddd4j-data'
TECH = {'jpa', 'mybatis', 'mybatisplus', 'panache', 'r2dbc'}


class DataStoreMatrixTest(unittest.TestCase):
    def test_modules_and_published_coordinates_match(self):
        project = ET.parse(DATA / 'pom.xml')
        model = project.findtext('./{*}modelVersion')
        self.assertIn(model, ('4.0.0', '4.1.0'))
        path = './{*}subprojects/{*}subproject' if model == '4.1.0' else './{*}modules/{*}module'
        modules = [item.text for item in project.findall(path)]
        bom = [item.text for item in ET.parse(ROOT / 'ddd4j-bom/pom.xml').findall(
            './{*}dependencyManagement/{*}dependencies/{*}dependency/{*}artifactId')]
        for prefix in ['ddd4j-data-event-store-', 'ddd4j-data-mq-store-']:
            expected = sorted(prefix + name for name in TECH)
            for entries in [modules, bom, [p.parent.name for p in DATA.glob(prefix + '*/pom.xml')]]:
                self.assertEqual(expected, sorted(name for name in entries if name.startswith(prefix)))
            for name in expected:
                pom = ET.parse(DATA / name / 'pom.xml')
                self.assertEqual(name, pom.findtext('./{*}artifactId'))
        for tech in TECH:
            name = 'ddd4j-data-' + tech
            self.assertIn(name, modules)
            self.assertIn(name, bom)
            for dep in ET.parse(DATA / name / 'pom.xml').findall('./{*}dependencies/{*}dependency'):
                if dep.findtext('{*}scope') != 'test':
                    self.assertNotIn('-store-', dep.findtext('{*}artifactId'))
