<p align="center">
  <img src="assets/ddd4j-logo-v2.png" alt="DDD4J" width="104">
</p>

<h1 align="center">DDD4J</h1>

<p align="center">
  <strong>面向 Java 的领域驱动设计、CQRS 与事件溯源组件库</strong>
</p>

<p align="center">
  <a href="#versions"><img src="https://img.shields.io/badge/Java-8%20%7C%2017%20%7C%2021-ED8B00" alt="Java 8 / 17 / 21"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-2563EB" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <a href="README.en.md">English</a> ·
  <a href="#start">快速开始</a> ·
  <a href="#maven">Maven</a> ·
  <a href="#samples">订单示例</a> ·
  <a href="#modules">模块</a> ·
  <a href="#versions">版本</a> ·
  <a href="#docs">文档</a> ·
  <a href="#contributing">贡献</a>
</p>

**DDD4J** 让 Java 应用在不同框架中复用领域模型。例如，订单聚合计算应付金额，决定如何处理重复支付。换用 Spring、Javalin 或 Quarkus 时，可以保留这些规则，分别接入各自的 HTTP 入口、事务和仓储实现。

<p align="center">
  <img src="assets/ddd4j-layers.svg" width="100%" alt="应用服务在事务中下单，领域模型根据报价计算金额，运行时和持久化适配器连接框架与数据库。">
</p>

**按 JDK 选择分支**　[JDK 8 · `feature/1.0.x`](https://github.com/ddd-4-java/ddd4j/tree/feature/1.0.x) · [JDK 17 · `feature/2.0.x`](https://github.com/ddd-4-java/ddd4j/tree/feature/2.0.x) · [JDK 21 · `feature/3.0.x`](https://github.com/ddd-4-java/ddd4j/tree/feature/3.0.x) · [兼容矩阵](#versions)

已有 Java 项目可以直接[引入核心模块](#maven)。需要完整 Web 应用时，从 [Spring Boot](https://github.com/ddd-4-java/ddd4j-boot)、[Javalin](https://github.com/ddd-4-java/ddd4j-javalin) 或 [Quarkus](https://github.com/ddd-4-java/ddd4j-quarkus) 开始。

<a id="start"></a>

## 快速开始 · 在 Java 中确认一笔支付

顾客买了两本单价 1,250 分的书。支付成功后收银端超时，又发了一次相同的请求。下面用示例项目中的[订单聚合](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java)验证重试时订单的状态保持不变。整个过程在内存中运行，无需数据库、Web 容器或支付渠道。

选择和分支匹配的 JDK，确保 Maven 能解析 Easy4J 快照。三条分支都可以在仓库根目录用 Bash 执行下面的命令，编译领域模块并生成类路径。

```bash
./mvnw -pl :ddd4j-sample-domain -am compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
```

使用 JDK 8 时，请展开[编译运行步骤](#jdk8)。

**JDK 17 和 21 · 启动 JShell**

```bash
domain=ddd4j-samples/ddd4j-sample-domain/target
jshell --class-path "$domain/classes:$(cat "$domain/classpath.txt")"
```

**下单并重试**　在 JShell 中粘贴以下代码。示例中的 `GoodsSkuOffer` 代表服务端查到的报价。金额以分计，客户端只指定商品和数量。

```java
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import java.time.LocalDateTime;
import java.util.List;

GoodsSkuOffer offer = new GoodsSkuOffer(5L, "Book", "Paperback", 1250L);
TradeOrderItem line = TradeOrderItem.fromOffer("shop-a", 1, offer, 2L);
TradeOrder order = TradeOrder.place("shop-a", "T001", 7L, List.of(line));

LocalDateTime now = LocalDateTime.now();
TradeOrder paid = order.confirmPayment(2500L, now, "checkout-T001");
TradeOrder retry = paid.confirmPayment(2500L, now.plusSeconds(5), "checkout-T001");

System.out.println(order.getGrossAmountCent());
System.out.println(order.getOrderState() + " -> " + paid.getOrderState());
System.out.println(retry == paid);
```

<a id="jdk8"></a>

<details>
<summary>JDK 8 · 用 javac 和 java 运行</summary>

**下单并重试**　将以下代码保存到 `ddd4j-samples/ddd4j-sample-domain/target/OrderDemo.java`。示例中的 `GoodsSkuOffer` 代表服务端查到的报价，金额以分计。

```java
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import java.time.LocalDateTime;
import java.util.Collections;

public class OrderDemo {
    public static void main(String[] args) {
        GoodsSkuOffer offer = new GoodsSkuOffer(5L, "Book", "Paperback", 1250L);
        TradeOrderItem line = TradeOrderItem.fromOffer("shop-a", 1, offer, 2L);
        TradeOrder order = TradeOrder.place("shop-a", "T001", 7L, Collections.singletonList(line));

        LocalDateTime now = LocalDateTime.now();
        TradeOrder paid = order.confirmPayment(2500L, now, "checkout-T001");
        TradeOrder retry = paid.confirmPayment(2500L, now.plusSeconds(5), "checkout-T001");

        System.out.println(order.getGrossAmountCent());
        System.out.println(order.getOrderState() + " -> " + paid.getOrderState());
        System.out.println(retry == paid);
        if (args.length > 0) {
            paid.confirmPayment(Long.parseLong(args[0]), now, "checkout-T001");
        }
    }
}
```

在仓库根目录编译并运行。

```bash
domain=ddd4j-samples/ddd4j-sample-domain/target
classpath="$domain/classes:$(cat "$domain/classpath.txt")"
javac -proc:none -cp "$classpath" -d "$domain" "$domain/OrderDemo.java"
java -cp "$domain:$classpath" OrderDemo
```

</details>

三条打印结果依次表示订单总额、支付前后的状态，以及重试是否返回同一个对象。

```text
2500
AWAITING_PAYMENT -> CONFIRMED
true
```

**验证金额冲突**　继续使用相同的幂等键，将支付金额改为 2,501 分。两种运行方式都会抛出 `TradeOrderStateConflict`。

- JDK 8 在原终端执行 `java -cp "$domain:$classpath" OrderDemo 2501`。
- JDK 17 和 21 在 JShell 中执行 `paid.confirmPayment(2501L, now, "checkout-T001")`，再输入 `/exit` 退出。

数据库中的并发控制见[订单示例](#samples)。

<a id="maven"></a>

## 在已有 Maven 项目中使用

在领域模块使用 `ddd4j-core` 定义自己的聚合和仓储接口。上面的 `TradeOrder` 和 `GoodsSkuOffer` 属于[示例项目](ddd4j-samples/ddd4j-sample-domain/pom.xml)。

保留现有父 POM，把下面的版本管理和依赖合并到应用的 `pom.xml`。下面以 JDK 17 为例。使用 JDK 8 或 21 时，将 BOM 版本替换为[版本表](#versions)中对应的快照。可以在[根 POM](pom.xml) 的 `revision` 中核对版本。

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.ddd4j</groupId>
            <artifactId>ddd4j-bom</artifactId>
            <version>2.0.x.20260630-SNAPSHOT</version>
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

[ddd4j-bom](ddd4j-bom/pom.xml) 只管理版本。把 `ddd4j-data-mybatisplus` 等实现放在基础设施模块，把 `ddd4j-runtime-spring` 和 `ddd4j-web-webmvc` 放在 Spring MVC 启动模块。需要继承构建插件时可选用 [ddd4j-parent](ddd4j-parent/pom.xml)。

<a id="samples"></a>

## 从订单聚合到 HTTP 接口

实际下单时，应用在同一个事务中读取报价、保存订单和明细。[CatalogService.place](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) 将事务交给应用的事务管理器。下面是[单行订单](ddd4j-samples/ddd4j-sample-domain/AGENTS.md)在租户事务回调中的核心代码。

```java
GoodsSkuOffer offer = session.goods().findOffer(shopId, skuCode);
TradeOrderItem item = TradeOrderItem.fromOffer(tenant, 1, offer, 2L);
TradeOrder order = TradeOrder.place(tenant, orderNo, shopId, Collections.singletonList(item));
return session.orders().save(order);
```

- **下单**　订单行保存成交时的单价。即使商品随后调价，原订单的应付金额也不变。
- **支付**　应用服务按租户锁定订单，再由聚合核对金额和幂等键。阻塞式实现使用 [TradeOrderRepository](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/TradeOrderRepository.java)，R2DBC 使用 [ReactiveTradeOrderRepository](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeOrderRepository.java)。
- **查询**　可以直接读取业务表，也可以用订单快照重建投影。对照[查询处理器](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/TradeOrderQueryHandler.java)和[完整示例](ddd4j-samples/README.md)选择读模型。

**运行 HTTP 示例**　准备独立的 MySQL 8.0.16+ 空库，通过运行环境传入 `CATALOG_JDBC_URL`、`CATALOG_DB_USER` 和 `CATALOG_DB_PASSWORD`。示例会创建四张业务表。按[启动说明](ddd4j-samples/README.md#启动默认订单示例)选择应用，再用[同一笔订单核对五种实现](ddd4j-samples/README.md#用同一笔订单核对五种实现)。

<a id="3-主要特性"></a>
<a id="5-maven-模块矩阵"></a>
<a id="modules"></a>

## 模块与架构

核心模块定义 Java 接口，运行时负责把接口接入容器。使用命令总线、事件溯源和可靠消息时，可以分别引入对应模块。[查看完整架构图](assets/ddd4j-architecture-v2.png)

| 业务职责 | 模块 |
| --- | --- |
| 定义聚合、仓储接口与领域事件 | [core](ddd4j-core/pom.xml) · [annotation](ddd4j-annotation/pom.xml) · [kit](ddd4j-kit/pom.xml) |
| 接收请求、识别当前用户、接入框架 | [web](ddd4j-web/pom.xml) · [auth](ddd4j-auth/pom.xml) · [runtime](ddd4j-runtime/pom.xml) |
| 保存聚合、缓存数据、投递消息 | [data](ddd4j-data/pom.xml) · [cache](ddd4j-cache/pom.xml) · [mq](ddd4j-mq/pom.xml) |
| 观察投影处理、接入扩展 | [metrics](ddd4j-metrics/pom.xml) · [extensions](ddd4j-extensions/pom.xml) |
| 用 ArchUnit 验证 Clean 或 COLA 分层 | [ddd-rules](ddd4j-ddd-rules/pom.xml) · [samples](ddd4j-samples/pom.xml) |
| 管理依赖和构建 | [bom](ddd4j-bom/pom.xml) · [dependencies](ddd4j-dependencies/pom.xml) · [parent](ddd4j-parent/pom.xml) |

### 选择持久化适配器

`Repository<M, ID>` 要求实现 `findById` 和 `save`。在业务接口中按需声明分页、批量操作等方法。动态条件用 `Query<M>` 表达，PO 字段访问限于 `withPO(...)` 作用域。

| 存储内容 | MyBatis-Plus 示例 | 何时引入 |
| --- | --- | --- |
| 聚合当前状态 | `ddd4j-data-mybatisplus` | 从业务表加载订单并保存变更 |
| 事件流与投影检查点 | `ddd4j-data-event-store-mybatisplus` | 用 `EventStore` 和 `EventSourcingRepository` 重放历史 |
| 待投递消息 | `ddd4j-data-mq-store-mybatisplus` | 在订单事务中写入 Outbox，提交后投递 |

三类存储可以独立选择。将后缀 `mybatisplus` 替换为 `mybatis`、`jpa`、`panache` 或 `r2dbc` 即可找到对应模块。使用 `AsyncEventStore` 或响应式投影时需引入 Reactor，R2DBC 适配器已声明该依赖。详见[事务边界](ddd4j-data/AGENTS.md)。

### 选择运行时

点击框架名查看本分支的启动步骤。表中列出各分支默认订单示例使用的框架版本和持久化方式。要比较同一框架下的普通、CQRS、Sa-Token 和 Shiro 入口，请查看[示例矩阵](ddd4j-samples/AGENTS.md#hosts)。Spring MVC 示例使用 [XML 配置的 WAR](ddd4j-samples/AGENTS.md#spring-hosts)。

| 订单示例 | Maven 运行时模块 | 持久化 | 1.0.x | 2.0.x | 3.0.x |
| --- | --- | --- | --- | --- | --- |
| [Spring MVC](ddd4j-samples/ddd4j-sample-spring/README.md) | [`ddd4j-runtime-spring`](ddd4j-runtime/ddd4j-runtime-spring/pom.xml) | JPA | 5.3.39 | 6.2.19 | 7.0.9 |
| [Javalin (Guice)](ddd4j-samples/ddd4j-sample-javalin/README.md) | [`ddd4j-runtime-guice`](ddd4j-runtime/ddd4j-runtime-guice/pom.xml) | MyBatis-Plus | 4.6.8 | 7.1.0 | 7.2.2 |
| [Quarkus](ddd4j-samples/ddd4j-sample-quarkus/README.md) | [`ddd4j-runtime-quarkus`](ddd4j-runtime/ddd4j-runtime-quarkus/pom.xml) | Panache | 1.13.7.Final | 3.40.1.2 | 3.38.2 |
| [Micronaut](ddd4j-samples/ddd4j-sample-micronaut/README.md) | [`ddd4j-runtime-micronaut`](ddd4j-runtime/ddd4j-runtime-micronaut/pom.xml) | MyBatis | 3.10.10 | 4.10.26 | 4.10.26 |
| [Vert.x](ddd4j-samples/ddd4j-sample-vertx/README.md) | [`ddd4j-runtime-vertx`](ddd4j-runtime/ddd4j-runtime-vertx/pom.xml) | R2DBC | 4.5.33 | 5.2.3 | 4.5.35 |
| [Helidon MP](ddd4j-samples/ddd4j-sample-helidon/README.md) | [`ddd4j-runtime-helidon`](ddd4j-runtime/ddd4j-runtime-helidon/pom.xml) | JPA | 1.4.19 | 3.2.22 | 3.2.18 |
| [Dropwizard](ddd4j-samples/ddd4j-sample-dropwizard/README.md) | [`ddd4j-runtime-dropwizard`](ddd4j-runtime/ddd4j-runtime-dropwizard/pom.xml) | MyBatis | 2.1.12 | 5.0.2 | 5.0.2 |

### 命令查询职责分离（CQRS）

应用服务可以直接调用仓储。如果需要按命令类型分派请求，参考 [CatalogCommands](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java) 怎样把商品和订单命令交给应用服务。

```bash
./mvnw -pl :ddd4j-core -am test
```

构建成功后，打开 [DefaultCommandBusCompatibilityTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java)。跟随 `execute` 调用，查看返回的 `R<T>`。成功用例断言 `getData()` 为 `order-42`，冲突用例断言 `getCode()` 为 `409`。完整结果见 `ddd4j-core/target/surefire-reports/`。

<a id="versions"></a>

## 版本与迁移

| 分支 | JDK | Maven Wrapper | Core 的 Jackson | JPA | BOM 快照 | CI |
| --- | --- | --- | --- | --- | --- | --- |
| [feature/1.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/1.0.x) | 8 | 3.9.16 | 2.18.11 | `javax.persistence` | `1.0.x.20260630-SNAPSHOT` | <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F1.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F1.0.x" alt="Verify feature/1.0.x"></a> |
| [feature/2.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/2.0.x) | 17 | 3.9.16 | 2.23.0 | `jakarta.persistence` | `2.0.x.20260630-SNAPSHOT` | <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F2.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F2.0.x" alt="Verify feature/2.0.x"></a> |
| [feature/3.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/3.0.x) | 21 | 4.0.0-rc-6 | 3.2.3 | `jakarta.persistence` | `3.0.x.20260630-SNAPSHOT` | <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F3.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F3.0.x" alt="Verify feature/3.0.x"></a> |

**升级 CQRS 调用方**　`CommandBus.execute(command)` 返回 `io.ddd4j.core.api.R<T>`。成功时从 `getData()` 读取数据，业务失败时检查 `getCode()` 和 `getMsg()`。更新后重新编译调用方。

旧的 `ddd4j-data-cqrs-*` 和框架投影适配器已移入对应的 `ddd4j-runtime-*`。Spring Data JPA 仓储由 `ddd4j-runtime-spring` 提供。升级前阅读[迁移指南](REFACTOR_MIGRATION.md)与[消息存储迁移](REFACTOR_MIGRATION.md#mq-store-2x)。

<a id="docs"></a>

## 文档与设计背景

- [系统架构](docs/8、ddd4j-Architecture.zh_CN.md)
- [技术方案与路线](docs/5、ddd4j-技术方案与路线.md)
- [版本规划](docs/6、ddd4j-产品与版本规划.md) · [1.0.x 架构](docs/8、ddd4j-1.0.x-Architecture.zh_CN.md) · [历史验证记录](docs/superpowers/historical-evidence-index.md)
- [领域模型](docs/7、ddd4j-领域模型设计.md) · [DDD 思维导图](docs/ddd/DDD%20思维导图.md) · [CQRS 思维导图](docs/ddd/CQRS%20思维导图.md)
- [源码导览](docs/superpowers/specs/2026-07-15-current-source-architecture-design.md) · [架构边界](docs/superpowers/specs/2026-06-29-ddd4j-boundary-rules-design.md) · [MQ 启动生命周期](docs/superpowers/plans/2026-09-10-mq-startup-lifecycle.md) · [Rust 移植](docs/DDD4R_MIGRATION.md)

项目借鉴了 Eric Evans 和 Vaughn Vernon 的领域驱动设计实践，API 设计参考了 [ddd-4-java](https://github.com/fuinorg/ddd-4-java) 和 [cqrs-4-java](https://github.com/fuinorg/cqrs-4-java)。

<a id="contributing"></a>

## 参与贡献

欢迎通过 [Issues](https://github.com/ddd-4-java/ddd4j/issues) 提交可复现的问题。请注明分支、JDK、持久化适配器和预期结果，移除凭据。向对应分支提交 Pull Request 时，附上回归测试与运行结果。

在仓库根目录运行完整构建。集成测试所需的服务见 [CI 配置](.github/workflows/verify.yml)。

```bash
./mvnw clean verify
```

## 许可证

[Apache License 2.0](LICENSE)
