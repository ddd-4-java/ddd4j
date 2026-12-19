<p align="center">
  <img src="assets/ddd4j-logo-v2.png" alt="DDD4J" width="104">
</p>

<h1 align="center">DDD4J</h1>

<p align="center">
  <strong>Write your domain model in Java and reuse its rules across frameworks.</strong>
</p>

<p align="center">
  <a href="pom.xml"><img src="https://img.shields.io/badge/Java-21-ED8B00" alt="Java 21"></a>
  <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F3.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F3.0.x" alt="Verify feature/2.0.x"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-2563EB" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <a href="README.md">简体中文</a> ·
  <a href="#start">Quickstart</a> ·
  <a href="#maven">Maven</a> ·
  <a href="#samples">Order example</a> ·
  <a href="#modules">Modules</a> ·
  <a href="#versions">Versions</a> ·
  <a href="#docs">Docs</a> ·
  <a href="#contributing">Contributing</a>
</p>

DDD4J provides Java interfaces for aggregates, repositories and domain events. Start with an application service that places an order. Add command query responsibility segregation (CQRS), event sourcing or reliable messaging as your use case evolves.

**This branch** · `feature/3.0.x` · JDK 21 · Jackson 3 · [Choose a branch](#versions)

| Goal | Start here |
| --- | --- |
| Try the command bus | [Run the core tests](#start) and inspect successful and conflicting order commands |
| Integrate an existing app | [Import the BOM](#maven) and add the core dependency to your domain module |
| Explore framework integrations | [Spring Boot](https://github.com/ddd-4-java/ddd4j-boot) · [Javalin](https://github.com/ddd-4-java/ddd4j-javalin) · [Quarkus](https://github.com/ddd-4-java/ddd4j-quarkus) |

<a id="start"></a>

## Quickstart · Try the command bus

Use JDK 21 and Maven settings with access to Easy4J snapshots. The repository includes the Maven 4.0.0-rc-6 Wrapper. Run the core tests from the repository root without starting a web application.

```bash
./mvnw -pl :ddd4j-core -am test
```

After a successful build, open [DefaultCommandBusCompatibilityTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java). Follow the `execute` call to the returned `R<T>`. The success case asserts that `getData()` is `order-42`. The conflict case checks for `409` from `getCode()`. See `ddd4j-core/target/surefire-reports/` for results.

<a id="maven"></a>

## Add DDD4J to a Maven project

Keep your existing parent POM and merge these sections into your application’s `pom.xml`. The example uses the [development snapshot on this branch](pom.xml).

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.ddd4j</groupId>
            <artifactId>ddd4j-bom</artifactId>
            <version>3.0.x.20260630-SNAPSHOT</version>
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

## Order example · What happens when a payment is retried?

A customer orders two items at 1,250 cents each. The checkout client submits a payment of 2,500 cents, times out and retries with the same idempotency key. Follow the [sample](ddd4j-samples/README.md) through three steps.

1. **Place the order.** The application calculates the total and stores the order and its line snapshots in one transaction.
2. **Confirm payment.** [TradeOrder.confirmPayment](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java) checks state and amount. An identical retry is allowed. Changing the amount to 2,501 cents raises `TradeOrderStateConflict`.
3. **Read the order.** Compare the [application service](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) and the [query handler](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/TradeOrderQueryHandler.java). The sample rebuilds projections from order snapshots. CQRS can also read business tables directly.

**Run the HTTP example.** Use an empty, dedicated MySQL 8.0.16+ database. Supply `CATALOG_JDBC_URL`, `CATALOG_DB_USER` and `CATALOG_DB_PASSWORD` through the environment. The sample creates four tables. [Start an application](ddd4j-samples/README.md#启动默认订单示例) and [compare five adapters with the same order](ddd4j-samples/README.md#用同一笔订单核对五种实现).

<a id="3-主要特性"></a>
<a id="5-maven-模块矩阵"></a>
<a id="modules"></a>

## Modules and architecture

![DDD4J](assets/ddd4j-architecture-v2.png)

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

The [sample matrix](ddd4j-samples/AGENTS.md#hosts) covers plain applications, CQRS, Sa-Token and Shiro. Compare [Spring MVC](ddd4j-samples/ddd4j-sample-spring/README.md) with the [XML-configured WARs](ddd4j-samples/AGENTS.md#spring-hosts).

| Framework | Maven artifact |
| --- | --- |
| Spring | [`ddd4j-runtime-spring`](ddd4j-runtime/ddd4j-runtime-spring/pom.xml) |
| Javalin (Guice) | [`ddd4j-runtime-guice`](ddd4j-runtime/ddd4j-runtime-guice/pom.xml) |
| Quarkus | [`ddd4j-runtime-quarkus`](ddd4j-runtime/ddd4j-runtime-quarkus/pom.xml) |
| Micronaut | [`ddd4j-runtime-micronaut`](ddd4j-runtime/ddd4j-runtime-micronaut/pom.xml) |
| Vert.x | [`ddd4j-runtime-vertx`](ddd4j-runtime/ddd4j-runtime-vertx/pom.xml) |
| Helidon | [`ddd4j-runtime-helidon`](ddd4j-runtime/ddd4j-runtime-helidon/pom.xml) |
| Dropwizard | [`ddd4j-runtime-dropwizard`](ddd4j-runtime/ddd4j-runtime-dropwizard/pom.xml) |

<a id="versions"></a>

## Versions and migration

| Branch | JDK | Maven Wrapper | Jackson | JPA |
| --- | --- | --- | --- | --- |
| [feature/1.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/1.0.x) | 8 | 3.9.16 | 2 | `javax.persistence` |
| [feature/2.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/2.0.x) | 17 | 3.9.16 | 2 | `jakarta.persistence` |
| **[feature/3.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/3.0.x)** | 21 | 4.0.0-rc-6 | 3 | `jakarta.persistence` |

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
