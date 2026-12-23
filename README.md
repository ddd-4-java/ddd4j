<p align="center">
  <a href="https://github.com/ddd-4-java/ddd4j"><img src="assets/ddd4j-logo-v2.png" alt="DDD4J" width="104"></a>
</p>

<h1 align="center">DDD4J</h1>

<p align="center">
  <strong>面向 Java 的领域驱动设计、CQRS 与事件溯源组件库</strong>
</p>

<p align="center">
  <a href="#versions"><img src="https://img.shields.io/badge/Language-Java-ED8B00" alt="Java"></a>
  <a href="#architecture"><img src="https://img.shields.io/badge/CQRS%20%26%20Events-1466CB" alt="CQRS &amp; Events"></a>
  <a href="#build"><img src="https://img.shields.io/badge/Build-Maven-A63232" alt="Maven"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-2563EB" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <a href="README.en.md">English</a> ·
  <a href="#quickstart">快速开始</a> ·
  <a href="#integration">接入项目</a> ·
  <a href="#samples">订单示例</a> ·
  <a href="#architecture">架构</a> ·
  <a href="#configuration">配置</a> ·
  <a href="#modules">模块</a> ·
  <a href="#versions">版本选择</a> ·
  <a href="#build">构建与测试</a> ·
  <a href="#docs">文档</a> ·
  <a href="#contributing">贡献</a>
</p>

**DDD4J** 让 Java 应用在不同框架中复用领域模型。订单聚合计算应付金额、判断能否取消订单，应用服务在事务中读取报价并保存订单。接入 [Spring Boot](https://github.com/ddd-4-java/ddd4j-boot)、[Javalin](https://github.com/ddd-4-java/ddd4j-javalin) 或 [Quarkus](https://github.com/ddd-4-java/ddd4j-quarkus) 时，框架负责装配仓储和 HTTP 入口，订单规则保持一致。

<p align="center">
  <img src="assets/ddd4j-layers.svg" width="100%" alt="应用服务协调下单事务，领域模型维护业务规则，适配器接入框架与数据库。">
</p>

第一次使用可以从[快速开始](#quickstart)入手。已有项目可直接[接入依赖](#integration)，或查看[订单示例](#samples)。

<a id="quickstart"></a>

## 快速开始 · 在 Java 中确认一笔支付

顾客买了两本单价 1,250 分的书。收银端在支付确认后超时，又提交了一次相同的请求。用仓库里的订单聚合验证这次重试。整个过程都在内存里运行，无需数据库、Web 容器或支付渠道。

```java
TradeOrder paid = order.confirmPayment(2500L, now);
TradeOrder retry = paid.confirmPayment(2500L, now.plusSeconds(5));
```

准备 Bash 和[当前分支要求的 JDK](#versions)，确保 Maven 能解析 Easy4J 依赖。已有源码时，在仓库根目录从 `./mvnw -v` 开始。

```bash
git clone https://github.com/ddd-4-java/ddd4j.git
cd ddd4j
./mvnw -v
domain=ddd4j-samples/ddd4j-sample-domain
if [ ! -f "$domain/pom.xml" ]; then
  domain=ddd4j-samples/ddd4j-sample-order-domain
fi
./mvnw -B -ntp -pl "$domain" -am compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
```

<details>
<summary>展开完整示例 · 创建、编译并运行 OrderDemo.java</summary>

在同一个终端运行。脚本按当前源码目录选择包名，把演示文件写到模块的 `target` 目录。`GoodsSkuOffer` 表示从服务端读取的报价。

```bash
target="$domain/target"
cp="$target/classes:$(cat "$target/classpath.txt")"
goods=io.ddd4j.sample.domain.goods.model
trade=io.ddd4j.sample.domain.trade.model
if [ -d "$domain/src/main/java/io/ddd4j/sample/order" ]; then
  goods=io.ddd4j.sample.order.domain.model
  trade=$goods
fi
cat > "$target/OrderDemo.java" <<JAVA
import $goods.GoodsSkuOffer;
import $trade.TradeOrder;
import $trade.TradeOrderItem;
import java.time.LocalDateTime;
import java.util.Collections;

public class OrderDemo {
    public static void main(String[] args) {
        GoodsSkuOffer offer = new GoodsSkuOffer(5L, "Book", "Paperback", 1250L);
        TradeOrderItem line = TradeOrderItem.fromOffer("shop-a", 1, offer, 2L);
        TradeOrder order = TradeOrder.place("shop-a", "T001", 7L, Collections.singletonList(line));

        LocalDateTime now = LocalDateTime.now();
        TradeOrder paid = order.confirmPayment(2500L, now);
        long amount = args.length == 0 ? 2500L : Long.parseLong(args[0]);
        TradeOrder retry = paid.confirmPayment(amount, now.plusSeconds(5));

        System.out.println(order.getGrossAmountCent());
        System.out.println(order.getOrderState() + " -> " + paid.getOrderState());
        System.out.println(retry == paid);
    }
}
JAVA
javac -proc:none -cp "$cp" -d "$target" "$target/OrderDemo.java"
java -cp "$target:$cp" OrderDemo
```

</details>

程序依次打印订单总额、支付前后的状态和重试是否返回同一个已确认对象。

```text
2500
AWAITING_PAYMENT -> CONFIRMED
true
```

再执行 `java -cp "$target:$cp" OrderDemo 2501`。把重试金额增加一分，聚合会抛出 `TradeOrderStateConflict`。实际服务还要处理并发写入和租户隔离，见[订单示例](#samples)。

<a id="integration"></a>

## 接入已有 Maven 项目

保留现有父 POM，在应用里定义 `ddd4j.version`，值取自目标分支[根 POM](pom.xml) 的 `revision` 或仓库中已发布的对应版本。导入 [ddd4j-bom](ddd4j-bom/pom.xml) 管理版本，再给领域模块添加 [ddd4j-core](ddd4j-core/pom.xml)。

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.ddd4j</groupId>
            <artifactId>ddd4j-bom</artifactId>
            <version>${ddd4j.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>io.ddd4j</groupId>
        <artifactId>ddd4j-core</artifactId>
    </dependency>
</dependencies>
```

用 [AggregateRoot](ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java) 定义自己的聚合，用 [Query](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/Query.java) 表达查询条件。`TradeOrder` 和 `GoodsSkuOffer` 属于[示例工程](ddd4j-samples/pom.xml)。把数据库实现放在基础设施模块，把容器和 HTTP 适配器放在启动模块。需要继承构建插件时，可选用 [ddd4j-parent](ddd4j-parent/pom.xml)。

<details>
<summary>可选 · 生成一个使用 MyBatis-Plus 和 H2 的配置管理项目</summary>

准备本维护线要求的 JDK、Python 3.9+ 和可解析 DDD4J、Easy4J 快照的 Maven 环境。示例使用 MyBatis-Plus 和内存数据库 H2。请在包含 [项目生成器](scripts/create-project.py) 和 [项目模板](templates/project/README.md.tpl) 的源码根目录执行，确保同级目录 `config-demo` 尚不存在。

如果使用尚未发布的版本，先安装所需模块。

```bash
./mvnw -B -pl ddd4j-bom,ddd4j-data/ddd4j-data-mybatisplus,ddd4j-ddd-rules/ddd4j-ddd-rules-clean -am install
```

```bash
python3 scripts/create-project.py ../config-demo --group-id org.example --artifact-id config-demo
cd ../config-demo
python3 scripts/verify.py
```

验证脚本执行 `clean verify` 并核对测试报告。你应该看到 **7 个测试通过**，包括配置更新、只加载当前页的关联数据、跨租户隔离、事务回滚和领域层依赖检查。

[生成器](scripts/create-project.py) 默认读取本仓库的 `revision`。用 `--package` 指定包名，或用 `--ddd4j-version` 选择同维护线的已验证快照。生成项目包含 Maven Wrapper、[项目指南](templates/project/AGENTS.md.tpl)、合并请求模板和 CI。

</details>

<a id="samples"></a>

## 订单示例 · 从门店报价到成交快照

下单请求只传门店、规格和购买数量，成交单价由服务端决定。应用在同一租户事务里读取门店报价，生成订单和明细，再一起保存。下面是单行订单的核心步骤。

```java
GoodsSkuOffer offer = session.goods().findOffer(shopId, skuCode);
TradeOrderItem item = TradeOrderItem.fromOffer(tenant, 1, offer, 2L);
TradeOrder order = TradeOrder.place(tenant, orderNo, shopId, Collections.singletonList(item));
return session.orders().save(order);
```

在[示例指南](ddd4j-samples/README.md)中选择普通模式的 Vert.x 应用。为它配置独立的 MySQL 演示库并按指南启动，示例会初始化表结构。以下请求使用演示租户头，限本机测试。若改过监听端口，请同步调整 `base`。

```bash
base=http://127.0.0.1:8084
tenant='X-Tenant-Id: shop-demo'
json='Content-Type: application/json'
curl -siS -H "$tenant" -H "$json" "$base/api/goods/BOOK" \
  -d '{"spuName":"Book","skuCode":"B1","skuName":"Paperback","salePriceCent":1250,"shopId":7}'
curl -siS -H "$tenant" -H "$json" "$base/api/orders/T001" \
  -d '{"shopId":7,"items":[{"skuCode":"B1","quantity":2}]}'
curl -siS -H "$tenant" "$base/api/orders/T001"
```

读回 `T001`，核对 `grossAmountCent=2500` 和第一条明细的 `unitPriceCent=1250`。商品后来调价时，原订单仍使用成交快照。重复演练前请换一个演示租户，避免重用订单号。

**并发支付。** 在事务中按租户和订单号读取并锁定订单，再调用聚合核对金额和状态。支持显式支付键的入口还会检查重试时的 `Idempotency-Key`。在提交前持久化变更，失败时一并回滚。用真实数据库的并发请求验证事务隔离。

<a id="architecture"></a>

## 订单规则、仓储与事件如何配合

| 职责 | 入口 | 下单时发生了什么 |
| --- | --- | --- |
| 请求 | [web](ddd4j-web/pom.xml) | HTTP 适配器解析租户、门店与商品，调用应用服务。 |
| 应用 | [CommandBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/CommandBus.java) | 可直接调用服务，或给命令总线发送命令，由执行器协调事务。 |
| 领域 | [AggregateRoot](ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java) | 订单聚合校验数量和状态，根据服务端报价计算总额。 |
| 存储 | [Repository](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/Repository.java) | 仓储恢复聚合，并在同一事务里保存订单与明细。 |
| 事件 | [DomainEventPublisher](ddd4j-core/src/main/java/io/ddd4j/core/ddd/event/DomainEventPublisher.java) | 发布订单发生的业务事实，供后续处理器消费。 |
| 查询 | [QueryBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/QueryBus.java) | 查询处理器可直接读业务表，也可读单独维护的订单投影。 |

### 如何选择读写模型

- **普通仓储**　用聚合表达业务规则，按主键加载和保存当前状态。列表可用 `Query` 组合条件、分页和投影。
- **命令查询职责分离（CQRS）**　写入走命令，查询走读模型。异步更新投影时，说明写入到可见之间的延迟，提供投影重建入口。
- **事件溯源**　需要从历史还原状态时，用 [EventStore](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/eventstore/EventStore.java) 保存事件流，由 [EventSourcingRepository](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/EventSourcingRepository.java) 重放。命令与查询分开后，仍可继续用普通仓储保存当前状态。

<a id="configuration"></a>

## 配置运行时与持久化

先选择负责启动和关闭资源的框架，再把仓储和事务绑定到同一个数据源。表中的链接分别指向运行时模块、基础示例和可替换的入口。

| 宿主 | 运行时 | 基础示例 | 读写分离 | 鉴权示例 |
| --- | --- | --- | --- | --- |
| Spring | [`spring`](ddd4j-runtime/ddd4j-runtime-spring/pom.xml) | [`spring`](ddd4j-samples/ddd4j-sample-spring/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-spring-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-spring-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-spring-shiro/README.md) |
| Javalin | [`guice`](ddd4j-runtime/ddd4j-runtime-guice/pom.xml) | [`javalin`](ddd4j-samples/ddd4j-sample-javalin/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-javalin-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-javalin-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-javalin-shiro/README.md) |
| Quarkus | [`quarkus`](ddd4j-runtime/ddd4j-runtime-quarkus/pom.xml) | [`quarkus`](ddd4j-samples/ddd4j-sample-quarkus/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-quarkus-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-quarkus-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-quarkus-shiro/README.md) |
| Micronaut | [`micronaut`](ddd4j-runtime/ddd4j-runtime-micronaut/pom.xml) | [`micronaut`](ddd4j-samples/ddd4j-sample-micronaut/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-micronaut-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-micronaut-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-micronaut-shiro/README.md) |
| Vert.x | [`vertx`](ddd4j-runtime/ddd4j-runtime-vertx/pom.xml) | [`vertx`](ddd4j-samples/ddd4j-sample-vertx/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-vertx-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-vertx-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-vertx-shiro/README.md) |
| Helidon MP | [`helidon`](ddd4j-runtime/ddd4j-runtime-helidon/pom.xml) | [`helidon`](ddd4j-samples/ddd4j-sample-helidon/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-helidon-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-helidon-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-helidon-shiro/README.md) |
| Dropwizard | [`dropwizard`](ddd4j-runtime/ddd4j-runtime-dropwizard/pom.xml) | [`dropwizard`](ddd4j-samples/ddd4j-sample-dropwizard/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-dropwizard-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-dropwizard-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-dropwizard-shiro/README.md) |

### 选择数据适配器

在 [data 模块](ddd4j-data/pom.xml)中核对当前分支支持的组合。聚合状态、历史事件和待投递消息有各自的存储职责，可按场景引入。

| 场景 | 选择与约束 |
| --- | --- |
| 关系型仓储 | MyBatis、MyBatis-Plus 适合显式 SQL 和 Mapper。JPA 和 Panache 适合实体映射与会话管理。 |
| 响应式访问 | 使用 R2DBC 时，把事务和连接生命周期绑定到订阅，验证取消后的回滚与释放。 |
| 可靠投递 | 跨进程发送订单事件时，可在订单事务中写入 Outbox，提交后再投递。消费端应能处理重复消息。 |

交易示例通常从环境读取 `CATALOG_JDBC_URL`、`CATALOG_DB_USER` 和 `CATALOG_DB_PASSWORD`。按所选入口的说明配置数据源和身份。真实服务应从可信身份取得租户，通过部署环境注入凭据，使用独立的数据库迁移流程。

<a id="modules"></a>

## Maven 模块

以下链接指向每组模块的 POM。名称省略 `ddd4j-` 前缀。

| 职责 | 模块 |
| --- | --- |
| 定义聚合、仓储接口、领域事件与通用类型 | [core](ddd4j-core/pom.xml) · [annotation](ddd4j-annotation/pom.xml) · [kit](ddd4j-kit/pom.xml) |
| 接收请求、获取身份、装配运行时 | [web](ddd4j-web/pom.xml) · [auth](ddd4j-auth/pom.xml) · [runtime](ddd4j-runtime/pom.xml) |
| 保存聚合、缓存数据和投递消息 | [data](ddd4j-data/pom.xml) · [cache](ddd4j-cache/pom.xml) · [mq](ddd4j-mq/pom.xml) |
| 收集指标并接入扩展 | [metrics](ddd4j-metrics/pom.xml) · [extensions](ddd4j-extensions/pom.xml) |
| 检查分层依赖并运行示例 | [ddd-rules](ddd4j-ddd-rules/pom.xml) · [samples](ddd4j-samples/pom.xml) |
| 统一依赖版本和构建约定 | [bom](ddd4j-bom/pom.xml) · [dependencies](ddd4j-dependencies/pom.xml) · [parent](ddd4j-parent/pom.xml) |

<a id="versions"></a>

## 版本选择与兼容性

从[维护分支](https://github.com/ddd-4-java/ddd4j/branches)选择与应用的 JDK、框架和持久化 API 匹配的源码。对照当前分支的文件检查以下约束。

| 检查项 | 依据 | 升级时检查 |
| --- | --- | --- |
| JDK · Maven | [`pom.xml`](pom.xml) · [Wrapper](.mvn/wrapper/maven-wrapper.properties) | 让 `JAVA_HOME` 与 `java.version` 匹配，使用仓库自带的 `./mvnw`。 |
| BOM | [bom](ddd4j-bom/pom.xml) · [dependencies](ddd4j-dependencies/pom.xml) | 统一 DDD4J 组件版本，检查应用自己的 BOM 是否覆盖了适配器依赖。 |
| JPA · Web | [data](ddd4j-data/pom.xml) · [web](ddd4j-web/pom.xml) | 核对实体注解、持久化提供者与宿主使用的 `javax` 或 `jakarta` 命名空间。 |
| CQRS | [CommandBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/CommandBus.java) | `execute` 返回 `R<T>`。成功读取 `getData()`，业务失败检查 `getCode()` 和 `getMsg()`。 |

<a id="build"></a>

## 构建与测试

先验证命令分派。下列命令只运行命令总线兼容测试。

```bash
./mvnw -B -ntp -pl :ddd4j-core -am test -Dtest=DefaultCommandBusCompatibilityTest -Dsurefire.failIfNoSpecifiedTests=false
```

打开 [DefaultCommandBusCompatibilityTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java)。成功用例确认原始命令只执行一次，结果为 `order-42`。冲突用例保留业务错误码 `409`。在 `ddd4j-core/target/surefire-reports/` 核对实际执行结果。

完整构建前，请按[持续集成配置](.github/workflows/verify.yml)准备当前分支所需的容器、服务与 Maven 仓库访问权限。

```bash
./mvnw clean verify
```

<a id="docs"></a>

## 文档与社区

- [系统架构](docs/8、ddd4j-Architecture.zh_CN.md)
- [技术方案与路线](docs/5、ddd4j-技术方案与路线.md)
- [领域模型](docs/7、ddd4j-领域模型设计.md) · [演进规划](docs/6、ddd4j-产品与版本规划.md) · [迁移指南](REFACTOR_MIGRATION.md)
- [示例指南](ddd4j-samples/README.md) · [Rust 移植](docs/DDD4R_MIGRATION.md) · [依赖维护](docs/weekly-dependencies.md)

项目借鉴了 Eric Evans 和 Vaughn Vernon 的领域驱动设计实践，API 设计参考了 [ddd-4-java](https://github.com/fuinorg/ddd-4-java) 和 [cqrs-4-java](https://github.com/fuinorg/cqrs-4-java)。

<a id="contributing"></a>

### 参与贡献

欢迎在 [Issues](https://github.com/ddd-4-java/ddd4j/issues) 中提供分支、JDK、持久化适配器、复现命令和脱敏后的结果。请向对应维护分支提交 [Pull Request](https://github.com/ddd-4-java/ddd4j/pulls)，并附上回归测试。

### 许可证

[Apache License 2.0](LICENSE)
