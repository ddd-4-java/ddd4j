<p align="center">
  <img src="assets/ddd4j-logo-v2.png" alt="DDD4J" width="104">
</p>

<h1 align="center">DDD4J</h1>

<p align="center">
  <strong>Domain-driven design, CQRS and event sourcing for Java</strong>
</p>

<p align="center">
  <a href="#versions"><img src="https://img.shields.io/badge/Java-8%20%7C%2017%20%7C%2021-ED8B00" alt="Java 8 / 17 / 21"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-2563EB" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <a href="README.md">简体中文</a> ·
  <a href="#start">Quickstart</a> ·
  <a href="#maven">Maven</a> ·
  <a href="#samples">Orders</a> ·
  <a href="#modules">Modules</a> ·
  <a href="#versions">Versions</a> ·
  <a href="#docs">Docs</a> ·
  <a href="#contributing">Contributing</a>
</p>

**DDD4J** lets Java applications share a domain model across frameworks. An order aggregate decides how much is due and how to handle a payment retry. Spring, Javalin and Quarkus applications can reuse those rules while choosing their own HTTP endpoints, transaction boundaries and repository implementations.

<p align="center">
  <img src="assets/ddd4j-layers.en.svg" width="100%" alt="Application services place orders in a transaction. The domain model calculates totals. Adapters connect the framework and database.">
</p>

**Choose a branch by JDK** · [JDK 8 · `feature/1.0.x`](https://github.com/ddd-4-java/ddd4j/tree/feature/1.0.x) · [JDK 17 · `feature/2.0.x`](https://github.com/ddd-4-java/ddd4j/tree/feature/2.0.x) · [JDK 21 · `feature/3.0.x`](https://github.com/ddd-4-java/ddd4j/tree/feature/3.0.x) · [Compatibility](#versions)

For an existing Java project, [add the core module](#maven). For a web application, start with [Spring Boot](https://github.com/ddd-4-java/ddd4j-boot), [Javalin](https://github.com/ddd-4-java/ddd4j-javalin) or [Quarkus](https://github.com/ddd-4-java/ddd4j-quarkus).

<a id="start"></a>

## Quickstart · Confirm a payment in Java

A customer buys two books at 1,250 cents each. The payment succeeds, but the checkout client times out and retries. Use the sample [order aggregate](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java) to verify that the second call leaves the confirmed order unchanged. Everything runs in memory, without a database, web server or payment provider.

Use the JDK for your branch and Maven settings that resolve Easy4J snapshots. On any of the three branches, run this command in Bash at the repository root to compile the domain module and build the classpath.

```bash
./mvnw -pl :ddd4j-sample-domain -am compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
```

For JDK 8, open the [compile and run instructions](#jdk8).

**JDK 17 and 21 · Start JShell**

```bash
domain=ddd4j-samples/ddd4j-sample-domain/target
jshell --class-path "$domain/classes:$(cat "$domain/classpath.txt")"
```

**Place the order and retry** · Paste the following into JShell. The `GoodsSkuOffer` stands in for a price fetched by the server. The client chooses a product and quantity. Prices are in cents.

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
<summary>JDK 8 · Run with javac and java</summary>

**Place the order and retry** · Save the following as `ddd4j-samples/ddd4j-sample-domain/target/OrderDemo.java`. The `GoodsSkuOffer` represents the server’s price in cents.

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

Compile and run from the repository root.

```bash
domain=ddd4j-samples/ddd4j-sample-domain/target
classpath="$domain/classes:$(cat "$domain/classpath.txt")"
javac -proc:none -cp "$classpath" -d "$domain" "$domain/OrderDemo.java"
java -cp "$domain:$classpath" OrderDemo
```

</details>

The three print statements show the order total, the state transition and whether the retry returned the same object.

```text
2500
AWAITING_PAYMENT -> CONFIRMED
true
```

**Check a payment conflict** · Reuse the same idempotency key with 2,501 cents. Both examples throw `TradeOrderStateConflict`.

- On JDK 8, run `java -cp "$domain:$classpath" OrderDemo 2501` in the same shell.
- On JDK 17 and 21, run `paid.confirmPayment(2501L, now, "checkout-T001")` in JShell, then type `/exit`.

See the [order sample](#samples) for concurrency control in the database.

<a id="maven"></a>

## Add DDD4J to a Maven project

Use `ddd4j-core` in your domain module to define your own aggregates and repository interfaces. The `TradeOrder` and `GoodsSkuOffer` classes above belong to the [sample project](ddd4j-samples/ddd4j-sample-domain/pom.xml).

Keep your existing parent POM and merge these sections into your application’s `pom.xml`. The example targets JDK 17. For JDK 8 or 21, use the BOM version in the [version table](#versions). Check `revision` in the [root POM](pom.xml) to confirm the version.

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

[ddd4j-bom](ddd4j-bom/pom.xml) manages versions. Put implementations such as `ddd4j-data-mybatisplus` in infrastructure and add `ddd4j-runtime-spring` and `ddd4j-web-webmvc` to the Spring MVC application. To inherit build plugins, see [ddd4j-parent](ddd4j-parent/pom.xml).

<a id="samples"></a>

## From an order aggregate to an HTTP endpoint

A real request needs a price lookup and a transaction that saves the order with its lines. [CatalogService.place](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) delegates transaction control to the application. Here is the [single-line order](ddd4j-samples/ddd4j-sample-domain/AGENTS.md) inside that tenant’s transaction callback.

```java
GoodsSkuOffer offer = session.goods().findOffer(shopId, skuCode);
TradeOrderItem item = TradeOrderItem.fromOffer(tenant, 1, offer, 2L);
TradeOrder order = TradeOrder.place(tenant, orderNo, shopId, Collections.singletonList(item));
return session.orders().save(order);
```

- **Ordering** · Each line captures the price at checkout. A later catalog price change leaves the existing order total intact.
- **Payment** · The service locks the order within the tenant before the aggregate checks the amount and idempotency key. Blocking adapters use [TradeOrderRepository](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/TradeOrderRepository.java). R2DBC uses [ReactiveTradeOrderRepository](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeOrderRepository.java).
- **Queries** · Read the business tables directly or rebuild a projection from order snapshots. Compare the [query handler](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/TradeOrderQueryHandler.java) with the [full sample](ddd4j-samples/README.md) to choose a read model.

**Run the HTTP example.** Use an empty, dedicated MySQL 8.0.16+ database. Supply `CATALOG_JDBC_URL`, `CATALOG_DB_USER` and `CATALOG_DB_PASSWORD` through the environment. The sample creates four tables. [Start an application](ddd4j-samples/README.md#启动默认订单示例) and [compare five adapters with the same order](ddd4j-samples/README.md#用同一笔订单核对五种实现).

<a id="3-主要特性"></a>
<a id="5-maven-模块矩阵"></a>
<a id="modules"></a>

## Modules and architecture

The core defines Java interfaces. Runtime modules bind them to a container. You can adopt command dispatch, event sourcing and reliable messaging independently. [View the full architecture diagram](assets/ddd4j-architecture-v2.png)

| Responsibility | Modules |
| --- | --- |
| Define aggregates, repository interfaces and domain events | [core](ddd4j-core/pom.xml) · [annotation](ddd4j-annotation/pom.xml) · [kit](ddd4j-kit/pom.xml) |
| Handle requests, identify users and bind the host framework | [web](ddd4j-web/pom.xml) · [auth](ddd4j-auth/pom.xml) · [runtime](ddd4j-runtime/pom.xml) |
| Persist aggregates, cache data and deliver messages | [data](ddd4j-data/pom.xml) · [cache](ddd4j-cache/pom.xml) · [mq](ddd4j-mq/pom.xml) |
| Monitor projections and integrate extensions | [metrics](ddd4j-metrics/pom.xml) · [extensions](ddd4j-extensions/pom.xml) |
| Check Clean or COLA boundaries with ArchUnit | [ddd-rules](ddd4j-ddd-rules/pom.xml) · [samples](ddd4j-samples/pom.xml) |
| Manage dependencies and builds | [bom](ddd4j-bom/pom.xml) · [dependencies](ddd4j-dependencies/pom.xml) · [parent](ddd4j-parent/pom.xml) |

### Choose a persistence adapter

Implement `findById` and `save` for `Repository<M, ID>`. Expose paging and batch operations where the use case needs them. Use `Query<M>` for dynamic predicates and scope persistence-only fields to `withPO(...)`.

| Stored data | MyBatis-Plus example | When to use it |
| --- | --- | --- |
| Aggregate state | `ddd4j-data-mybatisplus` | Load orders from business tables and save changes |
| Event streams and checkpoints | `ddd4j-data-event-store-mybatisplus` | Replay history with `EventStore` and `EventSourcingRepository` |
| Pending messages | `ddd4j-data-mq-store-mybatisplus` | Write to the outbox in the order transaction and dispatch after commit |

Choose each store independently. Replace the `mybatisplus` suffix with `mybatis`, `jpa`, `panache` or `r2dbc` for the other adapters. Add Reactor for `AsyncEventStore` or reactive projections. R2DBC already declares it. See [transaction boundaries](ddd4j-data/AGENTS.md).

### Choose a runtime

Select a framework for setup instructions on this branch. The table lists the framework versions and persistence adapters used by each branch’s default order samples. The [sample matrix](ddd4j-samples/AGENTS.md#hosts) compares the plain, CQRS, Sa-Token and Shiro applications. The Spring MVC samples use [XML-configured WARs](ddd4j-samples/AGENTS.md#spring-hosts).

| Order sample | Maven runtime module | Persistence | 1.0.x | 2.0.x | 3.0.x |
| --- | --- | --- | --- | --- | --- |
| [Spring MVC](ddd4j-samples/ddd4j-sample-spring/README.md) | [`ddd4j-runtime-spring`](ddd4j-runtime/ddd4j-runtime-spring/pom.xml) | JPA | 5.3.39 | 6.2.19 | 7.0.9 |
| [Javalin (Guice)](ddd4j-samples/ddd4j-sample-javalin/README.md) | [`ddd4j-runtime-guice`](ddd4j-runtime/ddd4j-runtime-guice/pom.xml) | MyBatis-Plus | 4.6.8 | 7.1.0 | 7.2.2 |
| [Quarkus](ddd4j-samples/ddd4j-sample-quarkus/README.md) | [`ddd4j-runtime-quarkus`](ddd4j-runtime/ddd4j-runtime-quarkus/pom.xml) | Panache | 1.13.7.Final | 3.40.1.2 | 3.38.2 |
| [Micronaut](ddd4j-samples/ddd4j-sample-micronaut/README.md) | [`ddd4j-runtime-micronaut`](ddd4j-runtime/ddd4j-runtime-micronaut/pom.xml) | MyBatis | 3.10.10 | 4.10.26 | 4.10.26 |
| [Vert.x](ddd4j-samples/ddd4j-sample-vertx/README.md) | [`ddd4j-runtime-vertx`](ddd4j-runtime/ddd4j-runtime-vertx/pom.xml) | R2DBC | 4.5.33 | 5.2.3 | 4.5.35 |
| [Helidon MP](ddd4j-samples/ddd4j-sample-helidon/README.md) | [`ddd4j-runtime-helidon`](ddd4j-runtime/ddd4j-runtime-helidon/pom.xml) | JPA | 1.4.19 | 3.2.22 | 3.2.18 |
| [Dropwizard](ddd4j-samples/ddd4j-sample-dropwizard/README.md) | [`ddd4j-runtime-dropwizard`](ddd4j-runtime/ddd4j-runtime-dropwizard/pom.xml) | MyBatis | 2.1.12 | 5.0.2 | 5.0.2 |

### Command query responsibility segregation (CQRS)

An application service can call its repositories directly. For dispatch by command type, see how [CatalogCommands](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java) routes catalog and order commands to the service.

```bash
./mvnw -pl :ddd4j-core -am test
```

After a successful build, open [DefaultCommandBusCompatibilityTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java). Follow the `execute` call to the returned `R<T>`. The success case asserts that `getData()` is `order-42`. The conflict case checks for `409` from `getCode()`. See `ddd4j-core/target/surefire-reports/` for results.

<a id="versions"></a>

## Versions and migration

| Branch | JDK | Maven Wrapper | Jackson in Core | JPA | BOM snapshot | CI |
| --- | --- | --- | --- | --- | --- | --- |
| [feature/1.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/1.0.x) | 8 | 3.9.16 | 2.18.11 | `javax.persistence` | `1.0.x.20260630-SNAPSHOT` | <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F1.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F1.0.x" alt="Verify feature/1.0.x"></a> |
| [feature/2.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/2.0.x) | 17 | 3.9.16 | 2.23.0 | `jakarta.persistence` | `2.0.x.20260630-SNAPSHOT` | <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F2.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F2.0.x" alt="Verify feature/2.0.x"></a> |
| [feature/3.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/3.0.x) | 21 | 4.0.0-rc-6 | 3.2.3 | `jakarta.persistence` | `3.0.x.20260630-SNAPSHOT` | <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F3.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F3.0.x" alt="Verify feature/3.0.x"></a> |

**Upgrading CQRS clients.** `CommandBus.execute(command)` returns `io.ddd4j.core.api.R<T>`. Read `getData()` on success and inspect `getCode()` and `getMsg()` on business failure. Recompile callers after upgrading.

The former `ddd4j-data-cqrs-*` modules and framework projection adapters now live in `ddd4j-runtime-*`. Spring Data JPA repositories ship in `ddd4j-runtime-spring`. Read the [migration guide](REFACTOR_MIGRATION.md) and [message store migration](REFACTOR_MIGRATION.md#mq-store-2x).

<a id="docs"></a>

## Documentation and design notes

- [System architecture](docs/8、ddd4j-Architecture.zh_CN.md) (most guides are in Chinese)
- [Technical roadmap](docs/5、ddd4j-技术方案与路线.md)
- [Release planning](docs/6、ddd4j-产品与版本规划.md) · [1.0.x architecture](docs/8、ddd4j-1.0.x-Architecture.zh_CN.md) · [Historical reports](docs/superpowers/historical-evidence-index.md)
- [Domain model](docs/7、ddd4j-领域模型设计.md) · [DDD map](docs/ddd/DDD%20思维导图.md) · [CQRS map](docs/ddd/CQRS%20思维导图.md)
- [Source tour](docs/superpowers/specs/2026-07-15-current-source-architecture-design.md) · [Architecture rules](docs/superpowers/specs/2026-06-29-ddd4j-boundary-rules-design.md) · [MQ startup](docs/superpowers/plans/2026-09-10-mq-startup-lifecycle.md) · [Rust port](docs/DDD4R_MIGRATION.md)

The design draws on the work of Eric Evans and Vaughn Vernon, with API inspiration from [ddd-4-java](https://github.com/fuinorg/ddd-4-java) and [cqrs-4-java](https://github.com/fuinorg/cqrs-4-java).

<a id="contributing"></a>

## Contributing

[Open an issue](https://github.com/ddd-4-java/ddd4j/issues) with a minimal reproduction, branch, JDK, persistence adapter and expected result. Remove credentials. Target the matching branch with your pull request and include a regression test and its result.

Run the full build from the repository root. See the [CI workflow](.github/workflows/verify.yml) for required services.

```bash
./mvnw clean verify
```

## License

[Apache License 2.0](LICENSE)
