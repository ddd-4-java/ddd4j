"""订单验收门禁须拒绝缺失、跳过、失败、替换用例以及宿主混入其他持久化实现。"""
import importlib.util
from pathlib import Path
import shutil
import tempfile
import unittest
import zipfile
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("sample_gate", Path(__file__).with_name("verify-sample-persistence.py"))
gate = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(gate)


class SamplePersistenceTest(unittest.TestCase):
    def test_quarkus_one_requires_the_javax_api_in_the_packaged_application(self):
        with tempfile.TemporaryDirectory() as tmp:
            libs = Path(tmp)
            api = libs / "jakarta.persistence.jakarta.persistence-api-2.2.3.jar"
            self.assertFalse(gate.has_javax_persistence(libs))
            with zipfile.ZipFile(api, "w") as jar:
                jar.writestr("jakarta/persistence/EntityManagerFactory.class", b"class")
            self.assertFalse(gate.has_javax_persistence(libs))
            with zipfile.ZipFile(api, "w") as jar:
                jar.writestr("javax/persistence/EntityManagerFactory.class", b"class")
            self.assertTrue(gate.has_javax_persistence(libs))
            shutil.copyfile(api, libs / "javax.persistence.javax.persistence-api-2.2.jar")
            self.assertFalse(gate.has_javax_persistence(libs))

    def test_rejects_mixed_reactor_models(self):
        pom = gate.ET.parse(gate.SAMPLES / "pom.xml")
        other = "modules" if gate.LINE == "3" else "subprojects"
        gate.ET.SubElement(pom.getroot(), other)
        with tempfile.TemporaryDirectory() as tmp, patch.object(gate, "SAMPLES", Path(tmp)):
            pom.write(Path(tmp) / "pom.xml")
            with self.assertRaises(ValueError):
                gate.declared_modules()

    def test_shared_business_is_not_implemented_in_runtime_hosts(self):
        modules = set(gate.declared_modules())
        self.assertIn(gate.PREFIX + "domain", modules)
        self.assertFalse(any(name.startswith(gate.PREFIX + "order-") for name in modules))
        self.assertEqual([], gate.host_boundary_errors(gate.SAMPLES))

    def test_rejects_duplicate_business_and_unscoped_goods_registration(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for owner, names in gate.SHARED_TYPES.items():
                sources = root / (gate.PREFIX + owner) / "src/main/java"
                sources.mkdir(parents=True)
                for name in names:
                    (sources / (name + ".java")).write_text("class " + name + " {}")
            self.assertEqual([], gate.host_boundary_errors(root))
            host = root / (gate.PREFIX + "quarkus") / "src/main/java"
            host.mkdir(parents=True)
            (host / "RbacService.java").write_text("package sample.rbac;\nclass RbacService {}")
            (host / "Boot.java").write_text("RepositoryRegistry.register(Goods.class, repository);")
            failures = gate.host_boundary_errors(root)
            self.assertTrue(any("RbacService 应只" in message for message in failures))
            self.assertTrue(any("独立业务包" in message for message in failures))
            self.assertTrue(any("注册演示商品仓储" in message for message in failures))

    def test_rejects_retired_goods_and_registration_of_shared_aggregate(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            host = root / (gate.PREFIX + "quarkus") / "src/main/java"
            host.mkdir(parents=True)
            (host / "Goods.java").write_text("class Goods {}")
            (host / "Boot.java").write_text("RepositoryRegistry.register(GoodsSpu.class, repository);")
            failures = gate.host_boundary_errors(root)
            self.assertTrue(any("已退役的商品模型" in issue for issue in failures))
            self.assertTrue(any("注册演示商品仓储" in issue for issue in failures))

    def test_shared_auth_and_protocol_libraries_are_host_provided(self):
        modules = [gate.PREFIX + layer for layer in gate.LAYERS]
        with tempfile.TemporaryDirectory() as tmp:
            samples = Path(tmp) / "ddd4j-samples"
            for path in [*(Path("ddd4j-samples") / name for name in modules), Path("ddd4j-bom")]:
                (Path(tmp) / path).mkdir(parents=True)
                shutil.copyfile(gate.SAMPLES.parent / path / "pom.xml", Path(tmp) / path / "pom.xml")
            with patch.object(gate, "SAMPLES", samples):
                for layer, artifact in (("adapter-http", "spring-web"), ("bootstrap", "ddd4j-auth-shiro")):
                    pom = samples / (gate.PREFIX + layer) / "pom.xml"
                    tree = gate.ET.parse(pom)
                    dep = next(d for d in tree.findall("./{*}dependencies/{*}dependency")
                               if d.findtext("{*}artifactId") == artifact)
                    dep.find("{*}scope").text = "compile"
                    tree.write(pom)
                    issues = []
                    gate.verify_shared_modules(modules, issues)
                    self.assertTrue(any(artifact in issue and "宿主提供" in issue for issue in issues), issues)

    def test_only_authenticated_spring_hosts_bind_the_shared_rbac_service(self):
        for suffix, adapter in (("", None), ("-cqrs", None), ("-satoken", "orderPermissions"), ("-shiro", "realm")):
            with self.subTest(suffix=suffix):
                app = gate.SAMPLES / (gate.PREFIX + "spring" + suffix) / "src/main"
                beans = gate.ET.parse(app / "webapp/WEB-INF/applicationContext.xml")
                rbac = "./{*}bean[@class='io.ddd4j.sample.bootstrap.rbac.RbacConfig']"
                self.assertEqual(2 if adapter else 0, len(beans.findall(rbac)))
                settings = beans.findall(rbac + "[@factory-method='springAccounts']")
                memberships = beans.findall(rbac + "[@factory-method='springMembers'][@id='membership']")
                self.assertEqual(1 if adapter else 0, len(memberships))
                if not adapter:
                    self.assertFalse(settings)
                    continue
                self.assertEqual(1, len(settings))
                self.assertEqual("springAccounts", settings[0].get("factory-method"))
                self.assertEqual(str(suffix == "-shiro").lower(),
                                 settings[0].find("./{*}constructor-arg").get("value"))
                binding = beans.find("./{*}bean[@id='" + adapter + "']")
                references = [argument.get("ref") for argument in binding.findall("./{*}constructor-arg")]
                self.assertIn(settings[0].get("id"), references)
                self.assertFalse((app / "resources/shiro.ini").exists())

    def test_sku_lock_retains_tenant_and_ordering(self):
        module = gate.SAMPLES / "ddd4j-sample-infrastructure-mybatisplus/src/main"
        mapper = gate.ET.parse(next(module.rglob("GoodsSkuMapper.xml")))
        lock = mapper.find("./select[@id='lockChildren']")
        self.assertEqual("true", lock.get("flushCache"))
        self.assertEqual("false", lock.get("useCache"))
        sql = " ".join(lock.text.split())
        self.assertIn("tenant_id = #{tenant} AND spu_id = #{spuId} AND deleted = 0", sql)
        self.assertTrue(sql.endswith("FOR UPDATE"))
        if gate.LINE == "1":
            self.assertNotIn("ORDER BY", sql)
            repo = next(module.rglob("MybatisPlusGoodsSpuRepositoryImpl.java")).read_text()
            self.assertIn(".sorted(Comparator.comparing(GoodsSkuPO::getId))", repo)
        else:
            self.assertTrue(sql.endswith("ORDER BY id FOR UPDATE"))
        self.assertNotIn("@InterceptorIgnore", next(module.rglob("GoodsSkuMapper.java")).read_text())

    def test_quarkus_keeps_schema_control_with_the_shared_migration(self):
        key = ("database.generation" if gate.LINE == "1" else "schema-management.strategy")
        for suffix in ("", "-shiro", "-satoken", "-cqrs"):
            path = gate.SAMPLES / ("ddd4j-sample-quarkus" + suffix) / "src/main/resources/application.properties"
            with self.subTest(host=suffix):
                values = [line for line in path.read_text().splitlines()
                          if line.startswith(("quarkus.hibernate-orm.database.generation=",
                                              "quarkus.hibernate-orm.schema-management.strategy="))]
                self.assertEqual(["quarkus.hibernate-orm." + key + "=none"], values)
                services = "devservices" if gate.LINE == "1" else "devservices.enabled"
                self.assertIn("quarkus.datasource." + services + "=false", path.read_text().splitlines())

    def test_servlet_descriptor_matches_the_framework_line(self):
        namespace, version = {
            "1": ("http://xmlns.jcp.org/xml/ns/javaee", "4.0"),
            "2": ("https://jakarta.ee/xml/ns/jakartaee", "6.0"),
            "3": ("https://jakarta.ee/xml/ns/jakartaee", "6.0"),
        }[gate.LINE]
        for host in gate.SPRING_HOSTS:
            with self.subTest(host=host):
                app = gate.SAMPLES / (gate.PREFIX + host) / "src/main/webapp/WEB-INF/web.xml"
                root = gate.ET.parse(app).getroot()
                self.assertEqual("{" + namespace + "}web-app", root.tag)
                self.assertEqual(version, root.get("version"))

    def test_spring_hosts_are_independent_xml_webapps(self):
        expected = {gate.PREFIX + name for name in ("spring", "spring-satoken", "spring-shiro", "spring-cqrs")}
        modules = set(gate.declared_modules())
        self.assertEqual(expected, {name for name in modules if name.startswith(gate.PREFIX + "spring")})
        for name in expected:
            with self.subTest(module=name):
                host = gate.SAMPLES / name
                pom = (host / "pom.xml").read_text()
                self.assertIn("<packaging>war</packaging>", pom)
                self.assertNotRegex(pom, "spring-boot|ddd4j-boot|<mainClass>")
                self.assertEqual({gate.INFRA + "jpa"},
                                 {d for d in gate.dependencies(name) if d.startswith(gate.INFRA)})
                xml = host / "src/main/webapp/WEB-INF"
                web = gate.ET.parse(xml / "web.xml")
                self.assertEqual("org.springframework.web.context.ContextLoaderListener",
                                 web.findtext(".//{*}listener-class"))
                self.assertEqual("org.springframework.web.servlet.DispatcherServlet",
                                 web.findtext(".//{*}servlet-class"))
                self.assertEqual("/WEB-INF/applicationContext.xml", web.findtext("./{*}context-param/{*}param-value"))
                self.assertEqual("/WEB-INF/spring-mvc.xml", web.findtext(".//{*}servlet/{*}init-param/{*}param-value"))
                self.assertEqual("/", web.findtext(".//{*}servlet-mapping/{*}url-pattern"))
                root = gate.ET.parse(xml / "applicationContext.xml")
                self.assertIsNotNone(root.find("./{*}import[@resource='classpath:/ddd4j-sample/spring-trade.xml']"))
                service = root.find("./{*}bean[@id='catalogService'][@destroy-method='close']")
                self.assertIsNotNone(service)
                self.assertEqual("io.ddd4j.sample.app.CatalogService", service.get("class"))
                self.assertEqual(["tradeTransactions", "eventPublisher", "tradeClock"],
                                 [arg.get("ref") for arg in service.findall("./{*}constructor-arg")])
                api = root.find("./{*}bean[@id='catalogApi']")
                if name == gate.PREFIX + "spring-cqrs":
                    self.assertIsNotNone(api)
                    self.assertEqual("fromService", api.get("factory-method"))
                    self.assertEqual("catalogService", api.find("./{*}constructor-arg").get("ref"))
                else:
                    self.assertIsNone(api)
                mvc = gate.ET.parse(xml / "spring-mvc.xml")
                self.assertIsNotNone(mvc.find("./{*}annotation-driven"))
                self.assertIsNotNone(mvc.find("./{*}component-scan"))
                self.assertIsNotNone(mvc.find("./{*}interceptors"))
                self.assertIsNotNone(mvc.find(".//{*}bean[@factory-bean='catalogCache'][@factory-method='idempotencyGuard']"))
                audit = "io.ddd4j.sample.adapter.http.spring.TradeOperationInterceptor"
                self.assertIsNotNone(mvc.find("./{*}interceptors/{*}bean[@class='" + audit + "']"))
                for source in (host / "src/main/java").rglob("*.java"):
                    self.assertNotRegex(source.read_text(), r"org\.springframework\.boot|@Configuration|@EnableWebMvc|static void main\(")

    def test_spring_war_rejects_leaked_dependencies_and_missing_descriptors(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(gate, "SAMPLES", Path(tmp)), \
                patch.object(gate, "SPRING_HOSTS", ("spring",)):
            target = Path(tmp) / "ddd4j-sample-spring/target"
            target.mkdir(parents=True)
            runtime = ["spring-webmvc", gate.INFRA + "jpa", "ddd4j-web-webmvc", "ddd4j-runtime-spring",
                       gate.PREFIX + "bootstrap", gate.PREFIX + "adapter-http", "ddd4j-cache", "mysql-connector-j"]
            for leak in (None, "spring-boot", "ddd4j-auth-spring", "shiro-core", "sa-token-core",
                         gate.INFRA + "r2dbc", "spring-webflux", gate.PREFIX + "spring-cqrs",
                         "jakarta.servlet-api", "tomcat-embed-core", "missing-xml", "missing-controller"):
                with self.subTest(leak=leak):
                    with zipfile.ZipFile(target / "ddd4j-sample-spring.war", "w") as war:
                        for jar in runtime + ([leak] if leak else []):
                            war.writestr("WEB-INF/lib/" + jar + "-1.jar", b"")
                        for descriptor in ("web.xml", "applicationContext.xml", "spring-mvc.xml"):
                            if leak != "missing-xml" or descriptor != "web.xml":
                                war.writestr("WEB-INF/" + descriptor, b"")
                        if leak != "missing-controller":
                            war.writestr("WEB-INF/classes/io/ddd4j/sample/spring/adapter/web/controller/CatalogTradeController.class", b"")
                    issues = []
                    gate.verify_spring_archives(issues)
                    self.assertEqual(bool(leak), bool(issues), issues)

    def test_protocol_adapters_do_not_assemble_services(self):
        for directory in gate.SAMPLES.glob("ddd4j-sample-*/src/main/java"):
            for source in directory.rglob("*.java"):
                if "adapter" in source.parts or source.name in ("CatalogTradeController.java", "ReactiveCatalogTradeController.java"):
                    self.assertNotRegex(source.read_text(), r"(?:R2dbcTradeSession\.open|CatalogRuntime\.start|new (?:Reactive)?CatalogService|new (?:Catalog|Reactive)OrderView|new Default(?:Command|Query)Bus)\(", source)

    def test_each_host_owns_its_protocol_adapter(self):
        for host in gate.REPORTS:
            if host in gate.LAYERS:
                continue
            sources = gate.SAMPLES / (gate.PREFIX + host) / "src/main/java"
            with self.subTest(host=host):
                adapters = list(sources.glob("**/adapter/web/*/*Trade*.java")) + list(
                    sources.glob("**/adapter/web/route/VertxOrderRoutes.java"))
                self.assertTrue(adapters, host)
                for adapter in adapters:
                    self.assertNotRegex(adapter.read_text(), r"import .*\.(?:start|bootstrap|infrastructure)\.", adapter)

    def test_shared_modules_follow_cola(self):
        issues = []
        gate.verify_structure(issues)
        self.assertEqual([], issues)
        for name in ("client", "domain", "app", "adapter-http", "bootstrap", "testkit",
                     "infrastructure-common", "infrastructure-jpa", "infrastructure-mybatis",
                     "infrastructure-mybatisplus", "infrastructure-panache", "infrastructure-r2dbc"):
            self.assertTrue((gate.SAMPLES / (gate.PREFIX + name) / "pom.xml").is_file(), name)

    def test_rejects_dependencies_across_layers(self):
        original = gate.dependencies
        for name, forbidden in (("domain", "client"), ("client", "domain"),
                                ("app", "infrastructure-common"), ("app", "infrastructure-r2dbc"),
                                ("adapter-http", "infrastructure-jpa"), ("infrastructure-r2dbc", "adapter-http"),
                                ("infrastructure-common", "app"), ("infrastructure-jpa", "infrastructure-mybatis")):
            def mutated(module):
                return original(module) | ({gate.PREFIX + forbidden} if module == gate.PREFIX + name else set())
            with self.subTest(module=name, dependency=forbidden), patch.object(gate, "dependencies", mutated):
                issues = []
                gate.verify_structure(issues)
                self.assertTrue(any(gate.PREFIX + name in message and gate.PREFIX + forbidden in message
                                    for message in issues), issues)

    def test_rejects_old_or_misplaced_shared_modules(self):
        with tempfile.TemporaryDirectory() as tmp:
            samples = Path(tmp) / "ddd4j-samples"
            modules = [gate.PREFIX + layer for layer in gate.LAYERS]
            for path in [*(Path("ddd4j-samples") / name for name in modules), Path("ddd4j-bom")]:
                (Path(tmp) / path).mkdir(parents=True)
                shutil.copyfile(gate.SAMPLES.parent / path / "pom.xml", Path(tmp) / path / "pom.xml")
            with patch.object(gate, "SAMPLES", samples):
                issues = []
                gate.verify_shared_modules(modules, issues)
                self.assertEqual([], issues)
                # 即便 package 与目录一致，技术实现也不能塞进 common，领域查询不能搬回 client。
                for layer, package in (("infrastructure-common", "infrastructure.jpa"), ("client", "client.query")):
                    package = "io.ddd4j.sample." + package
                    folder = samples / (gate.PREFIX + layer) / "src/main/java" / package.replace(".", "/")
                    folder.mkdir(parents=True)
                    (folder / "Misplaced.java").write_text(f"package {package};\nclass Misplaced {{}}\n")
                pom = samples / (gate.INFRA + "jpa") / "pom.xml"
                pom.write_text(pom.read_text().replace(gate.INFRA + "jpa", gate.PREFIX + "jpa"))
                gate.verify_shared_modules(modules + [gate.PREFIX + "jpa"], issues)
                self.assertTrue(any("样例聚合" in issue for issue in issues), issues)
                self.assertTrue(any("artifactId" in issue for issue in issues), issues)
                self.assertEqual(2, sum("Misplaced.java" in issue for issue in issues), issues)

    def test_selection_disallows_an_extra_or_missing_adapter(self):
        original = gate.dependencies
        for selected in (set(), {gate.PREFIX + "infrastructure-mybatis", gate.PREFIX + "infrastructure-r2dbc"}):
            with self.subTest(dependencies=selected), patch.object(
                    gate, "dependencies", lambda module: selected if module == gate.PREFIX + "vertx" else original(module)):
                issues = []
                gate.verify_structure(issues)
                self.assertEqual(1, len(issues))
                self.assertIn("sample-vertx ", issues[0])

    def test_each_required_scenario_is_present_in_its_own_sample(self):
        self.assertEqual(28, len([m for m in gate.REPORTS if m not in gate.LAYERS]))
        for module, suites in gate.REPORTS.items():
            for suite, required in suites.items():
                root = gate.SAMPLES / (gate.PREFIX + module) / "src/test/java"
                sources = list(root.rglob(suite + ".java"))
                self.assertEqual(1, len(sources), (module, suite))
                self.assertTrue(required)
                for method in required:
                    self.assertIn("void " + method + "(", sources[0].read_text(), (module, method))

    def test_missing_ignored_or_unsuccessful_reports_are_rejected(self):
        with tempfile.TemporaryDirectory() as temp, patch.object(gate, "SAMPLES", Path(temp)), patch.object(
                gate, "REPORTS", {"spring": {"SpringOrderHttpTest": {"mvc", "webflux"}}}):
            directory = Path(temp) / "ddd4j-sample-spring/target/surefire-reports"
            directory.mkdir(parents=True)
            report = directory / "TEST-io.ddd4j.sample.spring.SpringOrderHttpTest.xml"
            good = ('<testsuite name="io.ddd4j.sample.spring.SpringOrderHttpTest" tests="2" failures="0" errors="0" skipped="0">'
                    '<testcase classname="io.ddd4j.sample.spring.SpringOrderHttpTest" name="mvc"/>'
                    '<testcase classname="io.ddd4j.sample.spring.SpringOrderHttpTest" name="webflux"/></testsuite>')
            for xml in (None, good.replace("webflux", "other"), good.replace('skipped="0"', 'skipped="1"'),
                        good.replace('failures="0"', 'failures="1"'), good.replace('errors="0"', 'errors="1"'),
                        good.replace('name="webflux"/>', 'name="webflux"><skipped/></testcase>'), good):
                with self.subTest(report=xml):
                    if xml is not None:
                        report.write_text(xml)
                    issues = []
                    gate.verify_reports(issues)
                    self.assertEqual(xml != good, bool(issues))

    def test_nested_surefire_reports_preserve_the_owning_class(self):
        suite = "DropwizardCatalogCqrsHttpTest"
        owner = "io.ddd4j.sample.dropwizard.cqrs." + suite
        required = "nativeServerRebuildsPaidOrderFromMySqlOnRestart"
        with tempfile.TemporaryDirectory() as temp, patch.object(gate, "SAMPLES", Path(temp)), patch.object(
                gate, "REPORTS", {"dropwizard-cqrs": {suite: {required}}}):
            directory = Path(temp) / "ddd4j-sample-dropwizard-cqrs/target/surefire-reports"
            directory.mkdir(parents=True)
            parent = directory / f"TEST-{owner}.xml"
            nested = directory / f"TEST-{owner}$NativeOrderRequests.xml"
            parent.write_text(f'<testsuite name="{owner}" tests="0" failures="0" errors="0" skipped="0"/>')
            good = (f'<testsuite name="{owner}$NativeOrderRequests" tests="1" failures="0" errors="0" skipped="0">'
                    f'<testcase classname="{owner}" name="{required}"/></testsuite>')
            for xml in (None, good.replace('skipped="0"', 'skipped="1"'),
                        good.replace(f'classname="{owner}"', f'classname="{owner}$NativeOrderRequests"'), good):
                with self.subTest(report=xml):
                    if xml:
                        nested.write_text(xml)
                    issues = []
                    gate.verify_reports(issues)
                    self.assertEqual(xml != good, bool(issues))
