"""在 Maven 编译后，核对每个存储入口实际引用的基础类型，排除测试代码。"""
from pathlib import Path
import re
import subprocess

DATA = Path(__file__).resolve().parents[1] / "ddd4j-data"
# 技术后缀、入口前缀、每个入口都应直接使用的基础类型。
FOUNDATIONS = {
    "jpa": ("Jpa", "repository.JpaAggregateRepository"),
    "mybatis": ("Mybatis", "repository.MybatisStore"),
    "mybatisplus": ("MybatisPlus", "repository.MapperSession"),
    "panache": ("Panache", "transaction.PanacheTransactions"),
    "r2dbc": ("R2dbc", "repository.R2dbcStore"),
}


def verify_jpa_repositories():
    event = DATA / "ddd4j-data-event-store-jpa/target/classes/io/ddd4j/data"
    base = DATA / "ddd4j-data-jpa/target/classes/io/ddd4j/data"
    for path in event.rglob("*.class"):
        if event / "event/store/jpa" not in path.parents:
            raise SystemExit(f"JPA 事件或投影类位于统一包之外 {path}")
    for retired in ("JpaStore", "JpaProjectionPositionStore", "JpaTransactions"):
        if any(DATA.glob(f"ddd4j-data-*/target/classes/**/{retired}.class")):
            raise SystemExit(f"已退役的 JPA 类型重新出现 {retired}")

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
            "jakarta/persistence/TypedQuery.setLockMode", "jakarta/persistence/TypedQuery.setFlushMode",
            "registerToRegistry",
        },
        "jpa/repository/JpaAggregateRepository": {
            "jakarta/persistence/EntityTransaction.begin",
            "jakarta/persistence/EntityTransaction.commit", "jakarta/persistence/EntityTransaction.rollback",
        },
        "jpa/repository/impl/AbstractJpaAggregateRepository": {
            criteria + "count", criteria + "rows",
        },
        "jpa/repository/impl/BaseRepositoryImpl": {
            "jakarta/persistence/EntityManager.persist",
        },
        "event/store/jpa/repository/impl/EntityManagerProjectionPositionRepository": {
            "jakarta/persistence/EntityManager.find", "jakarta/persistence/EntityManager.persist",
            "jakarta/persistence/EntityManager.refresh", "jakarta/persistence/EntityManager.remove",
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
        invoked = set(re.findall(r"\binvoke\w+\s+.*// (?:InterfaceMethod|Method) ([^:]+):", bytecode))
        # Optional.ifPresent(entityManager::remove) 的方法引用保存在 invokedynamic 的引导参数中。
        bootstrap = bytecode.partition("BootstrapMethods:")[2]
        invoked.update(re.findall(r"(?m)^\s*#\d+ REF_invoke\w+ ([^:]+):", bootstrap))
        if expected - invoked:
            raise SystemExit(f"{name} 缺少实际调用 {sorted(expected - invoked)}")
        if name.endswith("/JpaEventStore"):
            if "jakarta/persistence/EntityManager.createQuery" in invoked:
                raise SystemExit("JpaEventStore 不得绕过事件仓储直接执行 JPQL")
            dispatched = set(re.findall(r"\binvokeinterface\s+.*// InterfaceMethod ([^:]+):", bytecode))
            missing = {method for method in expected if method.startswith(repository)} - dispatched
            if missing:
                raise SystemExit(f"JpaEventStore 必须通过事件仓储接口调用 {sorted(missing)}")


def main():
    paths = []
    required = set()
    for framework, (prefix, foundation) in FOUNDATIONS.items():
        for family in ("event", "mq"):
            classes = DATA / f"ddd4j-data-{family}-store-{framework}" / "target/classes"
            paths.append(classes)
            if family == "mq":
                entries = [f"{prefix}MQInboxStore", f"{prefix}MQOutboxStore"]
            else:
                entries = ["R2dbcAsyncEventStore" if framework == "r2dbc" else f"{prefix}EventStore"]
            for entry in entries:
                source = f"io.ddd4j.data.{family}.store.{framework}.{entry}"
                if not (classes / (source.replace(".", "/") + ".class")).is_file():
                    raise SystemExit(f"缺少编译入口 {source}，请先构建 {classes.parent.parent.name}")
                required.add((source, f"io.ddd4j.data.{framework}.{foundation}"))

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
    print(f"已确认 {len(paths)} 个存储模块、{len(required)} 个生产入口的基础类型引用")


if __name__ == "__main__":
    main()
