"""在源码、编译结果和真实报告三个层面检查交易样例的持久化选择。"""
import argparse
import zipfile
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

SAMPLES = Path(__file__).resolve().parents[1] / "ddd4j-samples"
PREFIX = "ddd4j-sample-"
INFRA = PREFIX + "infrastructure-"
HOSTS = {
    "spring": ("jpa", "SpringOrderHttpTest"),
    "quarkus": ("panache", "QuarkusCatalogHttpTest"),
    "javalin": ("mybatisplus", "JavalinEntryContractTest"),
    "micronaut": ("mybatis", "MicronautOrderControllerTest"),
    "dropwizard": ("mybatis", "NativeDefaultTest"),
    "helidon": ("jpa", "NativeBasicOrderTest"),
    "vertx": ("r2dbc", "VertxBasicMainTest"),
}
ADAPTERS = {"jpa": "Jpa", "mybatis": "Mybatis", "mybatisplus": "MybatisPlus",
            "panache": "Panache", "r2dbc": "R2dbc"}
PACKAGE = "io.ddd4j.sample.infrastructure."
SPI = "META-INF/services/" + PACKAGE + "CatalogDatabase$Adapter"
CONTRACT = "verifiesAggregatePersistenceContract"
REPORTS = {
    "app": {"TradeOrderJsonValueContractTest": {"goodsCommandRoundTripsPublicBodyProperties",
                                                "multiSkuCommandKeepsOnlyListAndPublicFields"}},
    "bootstrap": {
        "SharedRbacTest": {"idsNeverGrantTheRightsOfAMatchingRoleCode",
                           "springAccountsKeepTheSamePermissionsWithoutInventingARole",
                           "credentialsAreAcceptedButNeverReturnedToTheHttpClient",
                           "goodsQueryRestoresTheCallingRepositoryEvenOnFailure"},
        "CatalogTradeTest": {CONTRACT, "excludesRowsOutsideTheRequestedAlternatives",
                             "paymentRetryAfterPostCommitPublicationFailureDoesNotPublishTwice"},
        "CatalogArchitectureTest": {"catalogProductionClassesRespectColaBoundaries", "domainDependingOnAppIsRejected",
                                    "reactiveAndBlockingPathsShareBusinessLayers", "jdbcAndHttpAreDistinctArtifacts"},
        "R2dbcCatalogTest": {"commitsBeforePublishingAndRollsBackDuplicateSku",
                             "cancellationRollsBackParentAndSkuAndKeepsQueryScope"},
    },
}
HTTP = {
    "spring": {"mvc", "managesCatalogThroughTypedMvcResponses"},
    "quarkus": {CONTRACT, "nativeBearerAndCdiEventProtectTheFourTableTransaction"},
    "helidon": {CONTRACT, "defaultsAllowAnonymousOrderAndFilteredQuery"},
    "javalin": {CONTRACT, "anonymousEntryPersistsOrdersAcrossRestarts",
                "catalogManagementUsesNewPricesWithoutChangingOrderSnapshots"},
    "dropwizard": {CONTRACT, "anonymousDefaultRunsCreateAddPayAndFind"},
    "micronaut": {CONTRACT, "authenticatedAndAnonymousCatalogTradeUseTheSameFourTables"},
    "vertx": {"defaultApplicationAcceptsAnonymousOrders", "closeWaitsForAdmittedBusinessAfterTheClientResets"},
}
CQRS = {
    "spring": "nativeBusCommitsPaymentAndReopenedViewRebuildsFromFourTables",
    "micronaut": "nativeBusCommitsPaymentAndReopenedViewRebuildsFromFourTables",
    "quarkus": "nativeCommandBusAndCdiEventJoinFourTableTransactionAndSnapshotView",
    "helidon": "nativeServerRebuildsPaymentSnapshotAfterRestart",
    "javalin": "nativeServerRebuildsPaymentSnapshotAfterRestart",
    "dropwizard": "nativeServerRebuildsPaidOrderFromMySqlOnRestart",
    "vertx": "nativeBusPublishesCommittedPaymentAndProjectionRebuildsAfterRestart",
}
AUTH = {
    "spring": "nativeAuthAndRequestCleanup",
    "micronaut": "nativeLoginAndOrderAuthorization",
    "helidon": "actualNativeAuthenticationAndSharedOrder",
    "javalin": "nativeAuthenticationAndBusinessCleanup",
    "dropwizard": "nativeCredentialsPermissionsLogoutAndBusinessFailure",
    "vertx": "nativeCredentialsPermissionsLogoutAndBusinessFailure",
    "quarkus-satoken": "authorizedOrderUsesSharedStoreThroughPaymentAndLogout",
    "quarkus-shiro": "authorizedOrderUsesSharedStoreAndSessionLogoutRevokesAccess",
}
for host, (_, suite) in HOSTS.items():
    methods = HTTP[host]
    REPORTS[host] = {suite: methods}
    REPORTS[host + "-cqrs"] = {host.capitalize() + "CatalogCqrsHttpTest": {CQRS[host]}}
    for auth in ("satoken", "shiro"):
        auth_suite = {"spring": "Spring" + auth.capitalize() + "HttpTest",
                      "quarkus": "NativeSharedOrderAuthTest"}.get(host, "NativeAuthHttpTest")
        module = host + "-" + auth
        REPORTS[module] = {auth_suite: {AUTH[module if host == "quarkus" else host]}}

# 普通入口沿用圆括号格式，鉴权入口沿用方括号格式。两种请求共用字段和 JSON 访问器。
REPORTS["javalin"].update({
    "PlainJavalinDtoContractTest": {"goodsRequestsSupportBeanAndComponentAccess"},
    "GoodsRequestContractTest": {"createRequestKeepsFluentAccessorsAndJsonFields",
                                 "updateRequestKeepsFluentAccessorsAndJsonFields"},
})
for backend in ("satoken", "shiro"):
    REPORTS["javalin-" + backend].update({
        "CreateGoodsRequestContractTest": {"supportsBeanAndComponentAccessorsWithStableValueBehavior",
                                          "remainsSubclassableWithSymmetricValueEquality",
                                          "roundTripsCurrentLineJsonMapper",
                                          "usesOverriddenBeanAccessorForValueComparison"},
        "UpdateGoodsRequestContractTest": {"supportsBeanAndComponentAccessorsWithStableValueBehavior",
                                          "usesOverriddenBeanAccessorForValueComparison"},
    })

REPORTS["spring"]["CatalogTradeMvcContractTest"] = {"allTradeRoutesReturnTypedResults"}
REPORTS["spring-cqrs"]["SpringCatalogCqrsHttpTest"].update({
    "missingOrderCommandsDoNotCreateAProjection", "committedChangesAdvanceOnlyTheRequestedOrder",
})
REPORTS["spring-cqrs"]["SpringOrderProjectionTest"] = {"failedRefreshKeepsPriorPositionAndReportsRetry"}
REPORTS["bootstrap"]["R2dbcCatalogTest"].add("maintainsScopedGoodsAndSkuPrices")
REPORTS["infrastructure-jpa"] = {"CatalogMaintenanceTest": {"scopedPageAndSkuChangesKeepIdentityAndAudit"}}
REPORTS["quarkus-shiro"]["NativeSharedOrderAuthTest"].add("anonymousAndReadOnlyRequestsDoNotCreateOrders")
REPORTS["quarkus-satoken"]["NativeSharedOrderAuthTest"].add("unauthorizedRequestsCannotReadOrCreateOrders")
for backend in ("satoken", "shiro"):
    REPORTS["micronaut-" + backend]["NativeAuthHttpTest"].add("bearerSchemeCaseDoesNotChangeOrderAuthorization")
    REPORTS["javalin-" + backend]["NativeAuthHttpTest"].add("readerCanQueryButCannotMutateCatalog")
    REPORTS["spring-" + backend]["Spring" + backend.capitalize() + "HttpTest"].add(
        "nativeAuthWithContextPathAndRequestCleanup")
REPORTS["spring"].update({
    "SpringWebFluxHttpTest": {"webflux"},
    "CatalogTradeReactiveContractTest": {"allTradeRoutesReturnMonoOfResponseEntity"},
    "SampleReactiveConfigurationContractTest": {
        "publicApiExposesTheSameNativeAcceptHeaderDefault",
        "reactiveContextKeepsHeaderResolverSelectedAndNativeFallbackSeparate",
    },
})

# 交易和独立商品各有自己的 Quarkus 启动配置，两个入口都要真正运行。
REPORTS["quarkus"].update({
    "BasicOrderHttpTest": {"sharedOrderIsDirectlyCallableWithoutAuthentication"},
    "GoodsResourceTest": {"shouldSupportRichQueryPageListCount", "shouldCreateUpdateChangeStatusAndDelete"},
    "GoodsResourceCdiContractTest": {"resourceIsDiscoveredWithApplicationScope"},
})
REPORTS["vertx-cqrs"]["VertxCqrsApplicationMainTest"] = {
    "rejectsNonMysqlUrl", "refusesBlankJdbcUrl", "refusesMissingJdbcUrl",
}


REPORTS["app"]["AggregateInvariantTest"] = {
    "removingSkuKeepsTheRemainingSpecificationsImmutable",
    "rejectsAttachedSkuOnCreation", "rejectsDuplicateOrderLines", "retainsPendingEventsAcrossTransitions",
    "rejectsCorruptRestoredOrders", "rejectsCorruptRestoredProducts", "doesNotResurrectDrainedEvents",
}
REPORTS["bootstrap"]["CatalogTradeTest"].update({
    "replaysOriginalPaymentAfterRestartAndSubsequentChanges", "distinguishesLegacyReceiptsFromAnIncompleteMigration",
})
REPORTS["bootstrap"]["R2dbcCatalogTest"].update({
    "reactiveAggregateWritesRejectStaleSnapshots", "reactivePaymentSnapshotSurvivesCancellation",
})
REPORTS["bootstrap"]["StandaloneGoodsTest"] = {
    "lambdaAndDeclaredFieldsRestrictEveryWrite", "emptyAndUnsupportedConditionsNeverBecomeBulkWrites",
    "richUpdatePreservesStockAndDeletedStatusIsObservable", "equalPricesHaveStablePagesAndSubCentAmountsAreRejected",
}
REPORTS["bootstrap"]["RbacAuthorizationTest"] = {
    "omittedFieldsPreserveStatusAndGrantsWhileExplicitEmptyClearsThem",
    "disabledOrDeletedDirectoryEntriesCannotGrantThroughEitherIndex",
    "loginBasedUpdatesRetainIndependentIdentifiersAndExplicitlyDisabledState",
}
REPORTS["javalin-satoken"]["NativeAuthHttpTest"].update({
    "adminRoutesRequireLiveAdministratorRole", "nativeAuthenticationPreservesCallerServletFactories",
    "nativeAuthenticationRestoresCallerContext",
})
for backend in ("satoken", "shiro"):
    REPORTS["quarkus-" + backend].setdefault("NativeOrderAuthTest", set()).add(
        "profileUpdatesPreserveDisabledStatusAndRoleRevocationTakesEffectOnNextRequest")


def dependencies(module):
    pom = SAMPLES / module / "pom.xml"
    return {dep.findtext("{*}artifactId") for dep in ET.parse(pom).findall("./{*}dependencies/{*}dependency")
            if dep.findtext("{*}scope", "compile") in ("compile", "runtime")}


# 共享模块仅检查生产依赖。跨层集成测试由 bootstrap 以 test 作用域装入具体实现。
LAYERS = {
    "client": set(), "domain": set(), "app": {"client", "domain"},
    "adapter-http": {"app"}, "infrastructure-common": {"domain"},
    "bootstrap": {"adapter-http", "infrastructure-common"}, "testkit": {"domain"},
    **{"infrastructure-" + name: {"infrastructure-common"} for name in ADAPTERS},
}


RUNTIME_MODULES = {PREFIX + host + suffix for host in HOSTS for suffix in ("", "-cqrs", "-satoken", "-shiro")}
SHARED_TYPES = {
    "domain": {"User", "Role", "Permission", "GoodsSpu", "GoodsSku", "GoodsId", "GoodsStatus",
               "GoodsSkuOffer", "GoodsSpuQuery", "GoodsSpuRepository", "ReactiveGoodsSpuRepository",
               "TradeOrder", "TradeOrderItem", "TradeOrderQuery", "TradeOrderRepository", "ReactiveTradeOrderRepository",
               "UserRepository", "RoleRepository", "PermissionRepository"},
    "app": {"GoodsApplicationService", "RbacService"},
    "infrastructure-common": {"InMemoryGoodsSpuRepository", "InMemoryUserRepository", "InMemoryRoleRepository",
                              "InMemoryPermissionRepository"},
    "bootstrap": {"RbacConfig", "SaTokenSession", "ShiroSession", "ShiroRequestScope", "TradeRealm"},
    "client": {"UpdateUserCmd", "UpdateRoleCmd", "ConfirmTradePaymentCmd"},
    "adapter-http": {"GoodsResponse", "CreateGoodsRequest", "UpdateGoodsRequest", "SpringCatalogController",
                     "MicronautCatalogController", "JavalinCatalogRoutes", "VertxCatalogRoutes"},
}


def host_boundary_errors(samples):
    """同一个业务类型必须只有一个来源。宿主可声明原生路由、鉴权后端和生命周期。"""
    errors = []
    locations = {name: [] for names in SHARED_TYPES.values() for name in names}
    for source in samples.glob(PREFIX + "*/src/main/java/**/*.java"):
        module = source.relative_to(samples).parts[0]
        code = source.read_text(encoding="utf-8")
        if source.stem in {"Goods", "GoodsQuery", "GoodsRepository", "InMemoryGoodsRepository"}:
            errors.append(f"{source} 恢复了已退役的商品模型或仓储")
        if source.stem in locations:
            locations[source.stem].append(module)
        if "io.ddd4j.sample.order." in code:
            errors.append(f"{source} 引用了已迁移的业务包")
        if module in RUNTIME_MODULES:
            if re.search(r"^package [\w.]+\.(?:goods|rbac|domain|infrastructure|application)(?:\.|;)", code, re.M):
                errors.append(f"{source} 不应在宿主内维护独立业务包")
            if re.search(r"RepositoryRegistry\.(?:register|key)\(\s*Goods(?:Spu)?\.class", code):
                errors.append(f"{source} 不应在宿主启动时注册演示商品仓储")
    for owner, names in SHARED_TYPES.items():
        for name in sorted(names):
            if locations[name] != [PREFIX + owner]:
                errors.append(f"{name} 应只在 {owner} 实现，实际 {locations[name]}")
    return errors


REVISION = ET.parse(SAMPLES.parent / "pom.xml").findtext("./{*}properties/{*}revision", "")
LINE = REVISION.split(".", 1)[0]
SERVLET_API = {
    "1": {"javax.servlet-api", "javax.ws.rs-api", "javax.inject"},
    "2": {"jakarta.servlet-api", "jakarta.ws.rs-api", "jakarta.inject-api"},
    "3": {"jakarta.servlet-api", "jakarta.ws.rs-api", "jakarta.inject-api"},
}[LINE]

PROVIDED_APIS = {
    "adapter-http": {"spring-webmvc", "spring-web", "micronaut-http", "javalin", "vertx-web"} | SERVLET_API,
    "bootstrap": {"ddd4j-auth-shiro", "ddd4j-auth-satoken"},
}


def verify_shared_modules(modules, issues):
    expected = {PREFIX + layer for layer in LAYERS}
    for origin, names in (
            ("样例聚合", [name for name in modules if name.startswith(PREFIX) and name not in RUNTIME_MODULES]),
            ("模块目录", [pom.parent.name for pom in SAMPLES.glob(PREFIX + "*/pom.xml")
                          if pom.parent.name not in RUNTIME_MODULES]),
            ("BOM", [dep.text for dep in ET.parse(SAMPLES.parent / "ddd4j-bom/pom.xml").findall(
                "./{*}dependencyManagement/{*}dependencies/{*}dependency/{*}artifactId")
                     if dep.text.startswith(PREFIX) and dep.text not in RUNTIME_MODULES])):
        if sorted(names) != sorted(expected):
            issues.append(f"{origin} 共享模块缺失、多余或重复 {sorted(expected ^ set(names))}")
    for layer, required in LAYERS.items():
        module = PREFIX + layer
        directory = SAMPLES / module
        if not (directory / "pom.xml").is_file():
            issues.append(f"缺少 {module}/pom.xml")
            continue
        if ET.parse(directory / "pom.xml").findtext("{*}artifactId") != module:
            issues.append(f"{module} 目录与 artifactId 不一致")
        if layer in PROVIDED_APIS:
            entries = ET.parse(directory / "pom.xml").findall("./{*}dependencies/{*}dependency")
            for artifact in sorted(PROVIDED_APIS[layer]):
                scopes = [entry.findtext("{*}scope", "compile") for entry in entries
                          if entry.findtext("{*}artifactId") == artifact]
                if scopes != ["provided"]:
                    issues.append(f"{module} 的 {artifact} 必须由运行宿主提供，当前作用域 {scopes}")
        deps = dependencies(module)
        actual = {dep for dep in deps if dep.startswith(PREFIX)}
        wanted = {PREFIX + dep for dep in required}
        if actual != wanted:
            issues.append(f"{module} 生产依赖不符 {sorted(actual ^ wanted)}")
        data = {dep for dep in deps if dep.startswith("ddd4j-data-")}
        tech = layer.removeprefix("infrastructure-")
        if data != ({"ddd4j-data-" + tech} if tech in ADAPTERS else set()):
            issues.append(f"{module} 基础仓储依赖不符 {sorted(data)}")
        package = {"infrastructure-common": "infrastructure"}.get(
            layer, layer.replace("-", "."))
        prefix = "io.ddd4j.sample." + package
        root = directory / "src/main/java"
        for file in root.rglob("*.java"):
            path = file.relative_to(root).parent.as_posix().replace("/", ".")
            # 共享内存仓储和基础设施根包归 common，五种技术包分别归对应实现。
            belongs = path == prefix or (layer != "infrastructure-common" and path.startswith(prefix + "."))
            if layer == "domain":
                belongs = path in {prefix + "." + part for part in (
                    "goods.model", "goods.query", "goods.repository", "goods.exception", "trade.model", "trade.query",
                    "trade.repository", "trade.event", "trade.exception", "rbac.model", "rbac.repository",
                )}
            if layer == "client":
                # client.query 只开放 HTTP 分页参数，富查询及仓储类型必须留在 domain。
                belongs = path in {prefix + ".command", prefix + ".vo"} or (
                    path == prefix + ".query" and file.name == "CatalogPageQuery.java"
                    and not re.search(r"\b(?:extends|implements)\b|io\.ddd4j\.(?:core\.ddd|sample\.domain)\.",
                                      file.read_text(encoding="utf-8")))
            if layer == "infrastructure-common" and path in {prefix + ".rbac", prefix + ".goods"}:
                belongs = True
            if not belongs or not re.search(rf"^package {re.escape(path)};", file.read_text(encoding="utf-8"), re.M):
                issues.append(f"{module} 包或目录越层 {file.relative_to(root)}")


def declared_modules():
    """按维护线读取聚合 POM 的直接子模块，拒绝另一套模型混入。"""
    project = ET.parse(SAMPLES / "pom.xml")
    model = project.findtext("{*}modelVersion")
    expected = "4.1.0" if LINE == "3" else "4.0.0"
    node, other = ("subproject", "module") if LINE == "3" else ("module", "subproject")
    if model != expected or project.find(f"./{{*}}{other}s") is not None:
        raise ValueError(f"{LINE}.0.x 样例聚合要求 Maven 模型 {expected} 和 {node}s")
    return [element.text for element in project.findall(f"./{{*}}{node}s/{{*}}{node}")]


def verify_structure(issues):
    modules = declared_modules()
    verify_shared_modules(modules, issues)
    issues.extend(host_boundary_errors(SAMPLES))
    spring = [m for m in modules if m.startswith(PREFIX + "spring")]
    if sorted(spring) != sorted(PREFIX + name for name in SPRING_HOSTS):
        issues.append("Spring 只允许四个独立的 MVC WAR")
    for name in spring:
        path = SAMPLES / name
        if ET.parse(path / "pom.xml").findtext("{*}packaging") != "war":
            issues.append(f"{name} 必须按 WAR 打包")
        for filename in DESCRIPTORS:
            if not (path / "src/main/webapp/WEB-INF" / filename).is_file():
                issues.append(f"{name} 缺少 {filename}")
    for name in {PREFIX + key for key in REPORTS}:
        if name not in modules:
            issues.append(f"样例构建缺少 {name}")
    for name, title in ADAPTERS.items():
        provider = SAMPLES / (INFRA + name) / "src/main/resources" / SPI
        if name == "r2dbc":
            if provider.exists():
                issues.append("响应式模块不得注册到同步事务入口")
        elif not provider.is_file() or provider.read_text().strip() != PACKAGE + name + "." + title + "TradeSession":
            issues.append(f"{name} 的交易实现未正确注册")
    for host, (target, _) in HOSTS.items():
        suffixes = ("", "-cqrs", "-satoken", "-shiro")
        for suffix in suffixes:
            module = PREFIX + host + suffix
            expected = {target}
            deps = dependencies(module)
            actual = {a for a in ADAPTERS if INFRA + a in deps}
            unknown = {dep for dep in deps if dep.startswith(PREFIX) and dep[len(PREFIX):] not in LAYERS}
            if unknown:
                issues.append(f"{module} 引用了旧坐标或未知共享模块 {sorted(unknown)}")
            if actual != expected:
                issues.append(f"{module} 期望 {sorted(expected)} 实际 {sorted(actual)}")


def verify_bytecode(issues):
    for name, title in ADAPTERS.items():
        classes = SAMPLES / (INFRA + name) / "target/classes"
        base = "io.ddd4j.data." + name + "."
        package = PACKAGE + name + "."
        entity = "AuditEntityBase" if name == "jpa" else "TenantAwareEntity"
        suffix = "Entity" if name in ("panache", "jpa") else "PO"
        parents = {package + "entity." + model + suffix: base + "entity." + entity
                   for model in ("GoodsSpu", "GoodsSku", "TradeOrder", "TradeOrderItem")}
        for model in ("GoodsSpu", "TradeOrder"):
            repo = title + model + "Repository"
            api = ("Mybatis" if name == "mybatisplus" else title) + "AggregateRepository"
            parents[package + "repository." + repo] = base + "repository." + api
            parents[package + "repository.impl." + repo + "Impl"] = base + "repository.impl.BaseRepositoryImpl"
        text = subprocess.check_output(["javap", "-classpath", str(classes), *parents], text=True)
        for child, parent in parents.items():
            declaration = next((line for line in text.splitlines() if " " + child + " extends " in line), "")
            # 接口还会继承业务端口。去掉具体泛型实参后按完整类型名匹配每个直接父类型。
            signature = re.sub(r"<[^<>]*>", "", declaration).removesuffix(" {")
            inherited, _, contracts = signature.partition(" extends ")[2].partition(" implements ")
            if parent not in inherited.split(", "):
                issues.append(f"{child} 未继承 {parent}")
            if child.endswith("RepositoryImpl"):
                contract = child.replace(".repository.impl.", ".repository.").removesuffix("Impl")
                if contract not in contracts.split(", "):
                    issues.append(f"{child} 未实现 {contract}")
    # 在生产字节码检查实际调用，测试线程等待结果合法。
    reactive = {
        "app": "Reactive*.class", "adapter-http": "Reactive*.class",
        "bootstrap": "Reactive*.class",
        "infrastructure-r2dbc": "*.class", "spring": "*.class",
    }
    for name in (*reactive, "vertx", "vertx-cqrs", "vertx-shiro", "vertx-satoken"):
        classes = SAMPLES / (PREFIX + name) / "target/classes"
        if name == "spring":
            # 只检查测试用的响应式服务代码，HTTP 客户端断言可以等待响应。
            folder = classes.parent / "test-classes/io/ddd4j/sample/spring/webflux"
            files = [file for file in folder.glob("*.class") if "Test" not in file.name]
        else:
            files = list(classes.rglob(reactive.get(name, "*.class")))
            if name == "adapter-http":
                routes = classes / "io/ddd4j/sample/adapter/http/vertx/VertxCatalogRoutes.class"
                if routes.is_file():
                    files.append(routes)
                else:
                    issues.append("共享 HTTP 适配器缺少 Vert.x 路由字节码")
        if not files:
            issues.append(f"{name} 缺少响应式入口字节码")
            continue
        code = subprocess.check_output(["javap", "-p", "-c", *map(str, files)], text=True)
        forbidden = r"reactor/core/publisher/(?:Mono|Flux)\.(?:block\w*|subscribe|toIterable|toStream):"
        if name in reactive:
            forbidden += r"|Schedulers\.boundedElastic:|java/sql/|javax/sql/|java/util/concurrent/\w*Future\.(?:join|get):"
        if re.search(forbidden, code):
            issues.append(f"{name} 响应式入口包含阻塞操作或内部订阅")
        if (name.startswith("vertx") or name == "spring") and (
                "adapter/http/endpoint/ReactiveCatalogApi" not in code or "infrastructure/r2dbc/R2dbcTradeSession" not in code):
            issues.append(f"{name} 未接入响应式订单入口")


def verify_reports(issues):
    for module, expected in REPORTS.items():
        directory = SAMPLES / (PREFIX + module) / "target/surefire-reports"
        for suite, required in expected.items():
            files = list(directory.glob("TEST-*." + suite + ".xml"))
            if len(files) != 1:
                issues.append(f"{module} 缺少唯一的 {suite} 报告")
                continue
            # Surefire 可将外层方法记入 @Nested 报告，只有原声明类的同名用例才算通过。
            owner = files[0].stem.removeprefix("TEST-")
            executed = set()
            for path in [*files, *directory.glob(f"TEST-{owner}$*.xml")]:
                report = ET.parse(path).getroot()
                cases = report.findall("testcase")
                if (report.get("name") != path.stem.removeprefix("TEST-")
                        or len(cases) != int(report.get("tests", "-1"))
                        or any(report.get(key) != "0" for key in ("failures", "errors", "skipped"))
                        or any(case.find(key) is not None for case in cases for key in ("skipped", "error", "failure"))):
                    issues.append(f"{module}/{path.name} 存在失败、跳过或无效测试结果")
                executed.update(case.get("name") for case in cases if case.get("classname") == owner)
            missing = required - executed
            if missing:
                issues.append(f"{module}/{suite} 缺少用例 {sorted(missing)}")


SPRING_HOSTS = ("spring", "spring-satoken", "spring-shiro", "spring-cqrs")
DESCRIPTORS = ("web.xml", "applicationContext.xml", "spring-mvc.xml")


def has_javax_persistence(libs):
    """Quarkus 1 按 Jakarta 坐标打包 JPA 2，运行时仍须提供唯一的 javax 持久化接口。"""
    apis = list(libs.glob("*persistence-api-*.jar"))
    if len(apis) != 1:
        return False
    with zipfile.ZipFile(apis[0]) as api:
        return "javax/persistence/EntityManagerFactory.class" in api.namelist()


def verify_spring_archives(issues):
    """检查容器实际部署的描述符、控制器和运行依赖，测试依赖不得随包发布。"""
    for name in SPRING_HOSTS:
        root = SAMPLES / (PREFIX + name)
        target = root / "target"
        archive = target / (root.name + ".war")
        if list(target.glob("*.war")) != [archive]:
            issues.append(f"{name} 缺少唯一的 {archive.name}")
            continue
        with zipfile.ZipFile(archive) as war:
            entries = set(war.namelist())
            for filename in DESCRIPTORS:
                if "WEB-INF/" + filename not in entries:
                    issues.append(f"{name} 未打包 {filename}")
            package = name.replace("-", "/")
            controller = f"WEB-INF/classes/io/ddd4j/sample/{package}/adapter/web/controller/CatalogTradeController.class"
            if controller not in entries:
                issues.append(f"{name} 未打包订单控制器")
            if any("/webflux/" in entry or entry.endswith("ServletTestServer.class") for entry in entries):
                issues.append(f"{name} 混入测试入口")
            libs = {path.removeprefix("WEB-INF/") for path in entries
                    if path.startswith("WEB-INF/lib/") and path.endswith(".jar")}
        required = {"spring-webmvc", "ddd4j-web-webmvc", "ddd4j-runtime-spring", INFRA + "jpa",
                    PREFIX + "bootstrap", PREFIX + "adapter-http", "mysql-connector-j", "ddd4j-cache"}
        if name == "spring-cqrs":
            required.add("ddd4j-metrics")
        forbidden = {"spring-boot", "ddd4j-boot", "spring-webflux", "ddd4j-web-webflux", "tomcat-embed",
                     "jakarta.servlet-api", "javax.servlet-api", "reactor-netty", "r2dbc", PREFIX + "testkit",
                     PREFIX + "spring"}
        if name in ("spring-satoken", "spring-shiro"):
            required.add("ddd4j-auth-spring")
        else:
            forbidden.add("ddd4j-auth-spring")
        forbidden.update(INFRA + tech for tech in ADAPTERS if INFRA + tech not in required)
        for backend, engine in (("satoken", "sa-token-core"), ("shiro", "shiro-core")):
            group = required if name == "spring-" + backend else forbidden
            group.update({"ddd4j-auth-" + backend, engine})
        for artifact in required | forbidden:
            found = any(path.startswith("lib/" + artifact + "-") for path in libs)
            if found != (artifact in required):
                issues.append(f"{name} 运行依赖不符 {artifact}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reports", action="store_true", help="构建后核对真实继承关系和 Surefire 报告")
    parser.add_argument("--archives", action="store_true", help="检查 Spring MVC WAR 和 JDK 8 的 Quarkus 应用依赖")
    args = parser.parse_args()
    issues = []
    verify_structure(issues)
    if args.reports:
        verify_bytecode(issues)
        verify_reports(issues)
    if args.archives:
        verify_spring_archives(issues)
        if LINE == "1":
            for module in sorted(RUNTIME_MODULES):
                if module.startswith(PREFIX + "quarkus"):
                    libs = SAMPLES / module / "target/quarkus-app/lib/main"
                    if not has_javax_persistence(libs):
                        issues.append(f"{module} 的 Quarkus 1 产物缺少唯一可用的 javax.persistence API")
    if issues:
        sys.exit("\n".join(issues))
    print("已核对 12 个 COLA 共享模块、商品和 RBAC 唯一实现、五种持久化选择及七个 Runtime 的 28 个入口")
    if args.archives:
        print("已核对四个 Spring MVC WAR 的 XML、控制器与运行依赖隔离")
    if args.reports:
        count = sum(len(suites) for suites in REPORTS.values())
        print(f"已核对 20 个实体、10 对仓储、响应式入口与 {count} 个测试套件的报告")


if __name__ == "__main__":
    main()
