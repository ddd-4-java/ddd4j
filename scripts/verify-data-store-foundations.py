"""在 Maven 编译后，核对每个存储入口实际引用的基础类型，排除测试代码。"""
from pathlib import Path
import subprocess

DATA = Path(__file__).resolve().parents[1] / "ddd4j-data"
# 技术后缀、入口前缀、每个入口都应直接使用的基础类型。
FOUNDATIONS = {
    "jpa": ("Jpa", "repository.JpaStore"),
    "mybatis": ("Mybatis", "repository.MybatisStore"),
    "mybatisplus": ("MybatisPlus", "repository.MapperSession"),
    "panache": ("Panache", "transaction.PanacheTransactions"),
    "r2dbc": ("R2dbc", "repository.R2dbcStore"),
}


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
    print(f"已确认 {len(paths)} 个存储模块、{len(required)} 个生产入口的基础类型引用")


if __name__ == "__main__":
    main()
