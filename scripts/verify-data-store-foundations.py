"""在 Maven 编译后，核对每个存储入口实际引用的基础类型，排除测试代码。"""
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

DATA = Path(__file__).resolve().parents[1] / "ddd4j-data"
# 技术后缀、入口前缀、每个入口都应直接使用的基础类型。
FOUNDATIONS = {
    "jpa": ("Jpa", "repository.JpaAggregateRepository"),
    "mybatis": ("Mybatis", "transaction.MybatisTransactions"),
    "mybatisplus": ("MybatisPlus", "repository.MapperSession"),
    "panache": ("Panache", "transaction.PanacheTransactions"),
    "r2dbc": ("R2dbc", "transaction.R2dbcTransactions"),
}


def invocations(bytecode, interfaces_only=False):
    # 只认指令和方法引用，常量池中未使用的符号不能证明调用。
    if interfaces_only:
        pattern = r"\binvokeinterface\s+.*// InterfaceMethod ([^:]+):"
        # JDK 8 的 javap 以小写指令名输出方法句柄，高版本使用 REF_ 前缀。
        reference = r"(?:REF_invokeInterface|invokeinterface)"
    else:
        pattern = r"\binvoke\w+\s+.*// (?:InterfaceMethod|Method) ([^:]+):"
        reference = r"(?:REF_(?:invoke\w+|newInvokeSpecial)|invoke(?:virtual|static|special|interface)|newinvokespecial)"
    invoked = set(re.findall(pattern, bytecode))
    bootstrap = bytecode.partition("BootstrapMethods:")[2]
    invoked.update(re.findall(r"(?m)^\s*#\d+ " + reference + r" ([^:]+):", bootstrap))
    return invoked


def verify_dispatch(name, bytecode, expected):
    missing = expected - invocations(bytecode, interfaces_only=True)
    if missing:
        raise SystemExit(f"{name} 缺少仓储或 Mapper 接口调用 {sorted(missing)}")
    forbidden = {
        namespace + "/persistence/EntityManager." + method
        for namespace in ("javax", "jakarta")
        for method in ("createQuery", "createNativeQuery", "createNamedQuery", "persist", "merge", "remove")
    } | {"io/r2dbc/spi/Connection.createStatement", "io/r2dbc/spi/Connection.createBatch",
         "java/sql/Connection.prepareStatement", "java/sql/Connection.createStatement"}
    bypass = invocations(bytecode) & forbidden
    if bypass:
        raise SystemExit(f"{name} 绕过仓储直接操作数据库 {sorted(bypass)}")


def verify_adapters():
    # Plus 继承原生 MyBatis 入口，Panache 消息适配器继承 JPA，复用同一套读写检查。
    for framework in ("mybatis", "panache", "r2dbc", "jpa"):
        prefix = FOUNDATIONS[framework][0]
        for family in ("event", "mq"):
            module = DATA / f"ddd4j-data-{family}-store-{framework}"
            package = f"io/ddd4j/data/{family}/store/{framework}/"
            calls = {}
            if family == "event" and framework != "jpa":
                entry = "R2dbcAsyncEventStore" if framework == "r2dbc" else prefix + "EventStore"
                methods = {"findList", "findFromPosition"}
                methods.update({"insertBatch"} if framework == "mybatis" else {"count", "nextPosition", "insertData"})
                if framework == "r2dbc":
                    methods.add("initialize")
                contract = "StoredEventOperations" if framework == "mybatis" else prefix + "StoredEventRepository"
                calls[entry] = ("repository/" + contract, methods)
            if family == "mq" and framework in ("jpa", "mybatis", "r2dbc"):
                def contract(box):
                    return ("repository/" + box + "RecordOperations" if framework == "mybatis"
                            else "repository/" + prefix + box + "RecordRepository")

                calls[prefix + "MQInboxStore"] = (contract("Inbox"), {"insertIfAbsent"})
                calls[prefix + "MQOutboxStore"] = (contract("Outbox"), {
                    "insertData", "claim", "currentAttempts", "reschedule", "replay", "markPublished",
                })
            if family == "event" and framework == "mybatis":
                calls["repository/StoredEventOperations"] = ("mapper/EventMapper", {"version", "position"})
                calls["repository/impl/MybatisStoredEventRepositoryImpl"] = (
                    "mapper/EventMapper", {"insert", "read", "readAll"})
            if family == "mq" and framework == "mybatis":
                calls["repository/impl/MybatisInboxRecordRepositoryImpl"] = ("mapper/InboxRecordMapper", {"receive"})
                calls["repository/impl/MybatisOutboxRecordRepositoryImpl"] = ("mapper/OutboxRecordMapper", {
                    "insertData", "publish", "attempts", "retry", "replay",
                })
                calls["repository/OutboxRecordOperations"] = ("mapper/OutboxRecordMapper", {
                    "due", "claim", "load",
                })
            for entry, (interface, methods) in calls.items():
                path = module / "target/classes" / package / (entry + ".class")
                bytecode = subprocess.check_output(["javap", "-p", "-c", "-v", str(path)], text=True)
                verify_dispatch(entry, bytecode, {package + interface + "." + name for name in methods})
                if framework == "mybatis" and family == "mq" and entry.startswith("MybatisMQ"):
                    if any(call.startswith(package + "mapper/") and "RecordMapper." in call
                           for call in invocations(bytecode)):
                        raise SystemExit(f"{entry} 必须经消息仓储执行 Mapper 语句")


def require_inheritance(contract, implementation, parent, base, args, protocol, concrete):
    # javap 最上方的类声明来自实际 class 签名。必须匹配完整包名、直接父类型及每个泛型实参。
    interface = f"public interface {protocol} extends {parent}<{args}>"
    child = f"class {concrete} extends {base}<{args}> implements {protocol}"
    if not re.search("^" + re.escape(interface) + "(?:, |$)", contract, re.M):
        raise SystemExit(f"{protocol} 缺少直接父接口或泛型绑定 {interface}")
    if not re.search("^public (?:final )?" + re.escape(child) + "$", implementation, re.M):
        raise SystemExit(f"{concrete} 缺少直接父类、接口或泛型绑定 {child}")


def verify_foundation_repositories():
    root = "io.ddd4j.data."
    for tech in ("mybatis", "mybatisplus", "panache", "r2dbc"):
        prefix = FOUNDATIONS[tech][0]
        foundation = root + tech + ".repository."
        aggregate = foundation + ("Mybatis" if tech == "mybatisplus" else prefix) + "AggregateRepository"
        base = foundation + "impl.BaseRepositoryImpl"
        for record in ("StoredEvent", "InboxRecord", "OutboxRecord"):
            event = record == "StoredEvent"
            family = "event" if event else "mq"
            classes = DATA / f"ddd4j-data-{family}-store-{tech}/target/classes"
            package = f"{root}{family}.store.{tech}."
            contract = package + "repository." + prefix + record + "Repository"
            impl = package + "repository.impl." + prefix + record + "RepositoryImpl"
            shared = package.replace(".mybatisplus.", ".mybatis.")
            rows = shared.replace(".panache.", ".jpa.") if not event else shared
            composite = event and tech == "panache"
            entity = rows + "entity." + ("Panache" if composite else "") + record + "Entity"
            args = [shared + "model." + ("StoredEventRecord" if event else record), entity,
                    shared + "query." + record + "Query",
                    package + "entity.PanacheStoredEventId" if composite else "java.lang.Long"]
            if tech == "mybatis":
                args.insert(0, shared + "mapper." + ("Event" if event else record) + "Mapper")
            elif tech == "mybatisplus":
                args.insert(0, "com.baomidou.mybatisplus.core.mapper.BaseMapper<" + entity + ">")
            entry = ("R2dbcAsyncEventStore" if tech == "r2dbc" else prefix + "EventStore") if event else (
                prefix + "MQ" + record.removesuffix("Record") + "Store")

            def bytecode(fqcn):
                path = classes / (fqcn.replace(".", "/") + ".class")
                if not path.is_file():
                    raise SystemExit(f"缺少生产类型 {fqcn}")
                return subprocess.check_output(["javap", "-p", "-v", "-c", str(path)], text=True)

            repository = bytecode(impl)
            require_inheritance(bytecode(contract), repository, aggregate, base, ", ".join(args), contract, impl)
            owner = bytecode(package + entry)
            if impl.replace(".", "/") + '."<init>"' not in invocations(owner):
                raise SystemExit(f"{entry} 没有装配本框架的 {impl}")
            write = ("insertImmediate" if tech.startswith("mybatis") and record == "InboxRecord" else "insertData")
            if base.replace(".", "/") + "." + write not in invocations(repository):
                raise SystemExit(f"{impl} 未调用父类 {write}")
            if tech.startswith("mybatis"):
                operation = {"StoredEvent": "append", "InboxRecord": "withSavepoint", "OutboxRecord": "claimBatch"}
                required = shared.replace(".", "/") + "repository/" + record + "Operations." + operation[record]
                if required not in invocations(repository):
                    raise SystemExit(f"{impl} 未调用共享协议 {required}")


def verify_jpa_repositories():
    # 按项目声明选择持久化 API，不能根据待检字节码反推允许的包名。
    version = ET.parse(DATA.parent / "pom.xml").findtext("{*}properties/{*}java.version")
    namespaces = {"1.8": "javax", "17": "jakarta", "21": "jakarta"}
    if version not in namespaces:
        raise SystemExit(f"未识别的 Java 基线 {version}")
    persistence = namespaces[version] + "/persistence/"
    event = DATA / "ddd4j-data-event-store-jpa/target/classes/io/ddd4j/data"
    base = DATA / "ddd4j-data-jpa/target/classes/io/ddd4j/data"
    # 校验实际方法调用，避免只在字段、签名或测试中引用基础类型。
    package = "io/ddd4j/data/"
    repository = package + "event/store/jpa/repository/JpaStoredEventRepository."
    aggregate = package + "jpa/repository/JpaAggregateRepository."
    criteria = package + "jpa/repository/internal/JpaCriteriaQueries."
    calls = {
        "event/store/jpa/JpaEventStore": {
            repository + "lockLatestPosition", repository + "nextPosition",
            repository + "count", repository + "findList", repository + "insertData",
            aggregate + "executeIndependent",
        },
        "event/store/jpa/repository/impl/JpaStoredEventRepositoryImpl": {
            package + "jpa/repository/impl/BaseRepositoryImpl.insertData",
            package + "jpa/repository/impl/BaseRepositoryImpl.findDataById",
            "io/ddd4j/core/cqrs/eventstore/EventStoreTenant.current",
            criteria + "filter",
            persistence + "TypedQuery.setLockMode", persistence + "TypedQuery.setFlushMode",
            "registerToRegistry",
        },
        "jpa/repository/JpaAggregateRepository": {
            persistence + "EntityTransaction.begin",
            persistence + "EntityTransaction.commit", persistence + "EntityTransaction.rollback",
        },
        "jpa/repository/impl/AbstractJpaAggregateRepository": {
            criteria + "count", criteria + "rows",
        },
        "jpa/repository/impl/BaseRepositoryImpl": {
            persistence + "EntityManager.persist",
        },
        "event/store/jpa/repository/impl/EntityManagerProjectionPositionRepository": {
            persistence + "EntityManager.find", persistence + "EntityManager.persist",
            persistence + "EntityManager.refresh", persistence + "EntityManager.remove",
        },
        "event/store/jpa/JpaProjectionCommitter": {
            aggregate + "requireTransaction",
        },
    }
    # 直接继承与泛型由 StoredEventEntityMappingTest 反射核对。这里另查生产字节码，
    # 确保事件入口按接口分派，避免仅在字段上保留接口、运行时强转为默认实现。
    for name, expected in calls.items():
        path = (base if name.startswith("jpa/") else event) / (name + ".class")
        if not path.is_file():
            raise SystemExit(f"缺少 JPA 生产入口 {name}")
        bytecode = subprocess.check_output(["javap", "-p", "-c", "-v", str(path)], text=True)
        invoked = invocations(bytecode)
        if expected - invoked:
            raise SystemExit(f"{name} 缺少实际调用 {sorted(expected - invoked)}")
        if name.endswith("/JpaEventStore"):
            verify_dispatch(name, bytecode, {method for method in expected if method.startswith(repository)})


def main():
    for retired in ("JpaStore", "JpaProjectionPositionStore", "JpaTransactions", "MybatisStore", "R2dbcStore"):
        if any(DATA.glob(f"ddd4j-data-*/target/classes/**/{retired}.class")):
            raise SystemExit(f"已退役的存储类型重新出现 {retired}")
    paths = []
    required = set()
    for framework, (prefix, foundation) in FOUNDATIONS.items():
        for family in ("event", "mq"):
            classes = DATA / f"ddd4j-data-{family}-store-{framework}" / "target/classes"
            paths.append(classes)
            root = classes / "io/ddd4j/data"
            for path in root.rglob("*.class"):
                if root / family / "store" / framework not in path.parents:
                    raise SystemExit(f"存储类位于统一包之外 {path}")
            if family == "mq":
                entries = [f"{prefix}MQInboxStore", f"{prefix}MQOutboxStore"]
            else:
                entries = ["R2dbcAsyncEventStore" if framework == "r2dbc" else f"{prefix}EventStore"]
            for entry in entries:
                source = f"io.ddd4j.data.{family}.store.{framework}.{entry}"
                if not (classes / (source.replace(".", "/") + ".class")).is_file():
                    raise SystemExit(f"缺少编译入口 {source}，请先构建 {classes.parent.parent.name}")
                required.add((source, f"io.ddd4j.data.{framework}.{foundation}"))

    # 同一份实现必须真正被 Plus、Panache 复用，防止复制一套投递 SQL。
    for adapter, parent, family, names in (
            ("mybatisplus", "mybatis", "event", ("EventStore",)),
            ("mybatisplus", "mybatis", "mq", ("MQInboxStore", "MQOutboxStore")),
            ("panache", "jpa", "mq", ("MQInboxStore", "MQOutboxStore"))):
        for name in names:
            required.add((f"io.ddd4j.data.{family}.store.{adapter}.{FOUNDATIONS[adapter][0]}{name}",
                          f"io.ddd4j.data.{family}.store.{parent}.{FOUNDATIONS[parent][0]}{name}"))

    output = subprocess.check_output(["jdeps", "-verbose:class", "-filter:none", *paths], text=True)
    references = set()
    owner = None
    for line in output.splitlines():
        fields = line.split()
        if len(fields) >= 3 and fields[1] == "->":
            references.add((fields[0], fields[2]))
            owner = None
        elif len(fields) == 2 and fields[1].startswith("("):
            # JDK 8 单独输出所属类，随后每行列出一个依赖。
            owner = fields[0]
        elif owner and len(fields) >= 2 and fields[0] == "->":
            references.add((owner, fields[1]))
        else:
            owner = None
    missing = required - references
    if missing:
        raise SystemExit("\n".join(f"缺少基础类型引用 {src} -> {dest}" for src, dest in sorted(missing)))
    verify_jpa_repositories()
    verify_adapters()
    verify_foundation_repositories()
    print(f"已确认 {len(paths)} 个存储模块、{len({source for source, _ in required})} 个生产入口、12 个专用仓储的直接继承、泛型及父类调用")


if __name__ == "__main__":
    main()
