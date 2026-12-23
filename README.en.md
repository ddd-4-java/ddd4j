<p align="center">
  <a href="https://github.com/ddd-4-java/ddd4j"><img src="assets/ddd4j-logo-v2.png" alt="DDD4J" width="104"></a>
</p>

<h1 align="center">DDD4J</h1>

<p align="center">
  <strong>Domain-driven design, CQRS and event sourcing for Java.</strong>
</p>

<p align="center">
  <a href="#versions"><img src="https://img.shields.io/badge/Language-Java-ED8B00" alt="Java"></a>
  <a href="#architecture"><img src="https://img.shields.io/badge/CQRS%20%26%20Events-1466CB" alt="CQRS &amp; Events"></a>
  <a href="#build"><img src="https://img.shields.io/badge/Build-Maven-A63232" alt="Maven"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-2563EB" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <a href="README.md">简体中文</a> ·
  <a href="#quickstart">Quickstart</a> ·
  <a href="#integration">Integration</a> ·
  <a href="#samples">Orders</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#configuration">Configuration</a> ·
  <a href="#modules">Modules</a> ·
  <a href="#versions">Compatibility</a> ·
  <a href="#build">Build and test</a> ·
  <a href="#docs">Docs</a> ·
  <a href="#contributing">Contributing</a>
</p>

**DDD4J** lets Java applications share domain models across frameworks. An order aggregate calculates the amount due and decides whether an order can be cancelled. An application service reads the quote and saves the order in a transaction. [Spring Boot](https://github.com/ddd-4-java/ddd4j-boot), [Javalin](https://github.com/ddd-4-java/ddd4j-javalin) and [Quarkus](https://github.com/ddd-4-java/ddd4j-quarkus) each wire repositories and HTTP endpoints around the same order rules.

<p align="center">
  <img src="assets/ddd4j-layers.en.svg" width="100%" alt="Application services coordinate orders. The domain model enforces business rules. Adapters connect frameworks and databases.">
</p>

Start with the [quickstart](#quickstart), [add the dependencies](#integration) to an existing application or explore the [order examples](#samples).

<a id="quickstart"></a>

## Quickstart · Confirm a payment in Java

A customer buys two books for 1,250 cents each. The checkout client times out after the payment is confirmed and retries the same request. Try this with the sample order aggregate. Everything runs in memory without a database, web server or payment provider.

```java
TradeOrder paid = order.confirmPayment(2500L, now);
TradeOrder retry = paid.confirmPayment(2500L, now.plusSeconds(5));
```

Use Bash and the [JDK for your branch](#versions). Maven needs access to the Easy4J dependencies. If you already have the source, start with `./mvnw -v` at the repository root.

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
<summary>Show the complete example · Create, compile and run OrderDemo.java</summary>

Run this in the same terminal. The script selects the package names from the source layout and writes the demo to the module’s `target` directory. `GoodsSkuOffer` represents a server-side quote.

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

The program prints the order total, the state transition and whether the retry returns the same confirmed order instance.

```text
2500
AWAITING_PAYMENT -> CONFIRMED
true
```

Run `java -cp "$target:$cp" OrderDemo 2501` to retry with one extra cent. The aggregate throws `TradeOrderStateConflict`. See the [order example](#samples) for concurrent writes and tenant isolation in an HTTP application.

<a id="integration"></a>

## Add DDD4J to a Maven project

Keep your parent POM. Set `ddd4j.version` in the application to the `revision` in your branch’s [root POM](pom.xml) or the corresponding published version. Import [ddd4j-bom](ddd4j-bom/pom.xml) to align versions and add [ddd4j-core](ddd4j-core/pom.xml) to the domain module.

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

Model your aggregates with [AggregateRoot](ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java) and express filters with [Query](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/Query.java). `TradeOrder` and `GoodsSkuOffer` belong to the [sample projects](ddd4j-samples/pom.xml). Keep database implementations in the infrastructure module and container and HTTP adapters in the bootstrap module. Inherit [ddd4j-parent](ddd4j-parent/pom.xml) if you want its build plugins.

<details>
<summary>Optional · Generate a configuration service using MyBatis-Plus and H2</summary>

Use the JDK required by your maintenance line, Python 3.9+ and Maven settings that resolve DDD4J and Easy4J snapshots. The example uses MyBatis-Plus and an in-memory H2 database. Run from a checkout containing the [generator](scripts/create-project.py) and [project template](templates/project/README.md.tpl). Make sure the sibling directory `config-demo` does not exist.

For an unpublished version, install the required modules first.

```bash
./mvnw -B -pl ddd4j-bom,ddd4j-data/ddd4j-data-mybatisplus,ddd4j-ddd-rules/ddd4j-ddd-rules-clean -am install
```

```bash
python3 scripts/create-project.py ../config-demo --group-id org.example --artifact-id config-demo
cd ../config-demo
python3 scripts/verify.py
```

The verification script runs `clean verify` and checks the reports. Expect **7 passing tests** covering configuration updates, fetching associations for the requested page only, tenant isolation, rollback and domain dependencies.

The [generator](scripts/create-project.py) reads the repository’s `revision` by default. Use `--package` to set the Java package or `--ddd4j-version` for a verified snapshot on your maintenance line. The project includes the Maven Wrapper, [project guide](templates/project/AGENTS.md.tpl), a pull request template and CI.

</details>

<a id="samples"></a>

## Order example · From store quote to order snapshot

An order request supplies the store, SKU and quantity. The server determines the price. In one tenant-scoped transaction, the application reads the store quote, constructs the order and saves it with its lines. Here is the core of a one-line order.

```java
GoodsSkuOffer offer = session.goods().findOffer(shopId, skuCode);
TradeOrderItem item = TradeOrderItem.fromOffer(tenant, 1, offer, 2L);
TradeOrder order = TradeOrder.place(tenant, orderNo, shopId, Collections.singletonList(item));
return session.orders().save(order);
```

Follow the [sample guide](ddd4j-samples/README.md) to configure a dedicated MySQL demo database and start the plain Vert.x application. The sample initializes its schema. Use the demo tenant header only in local tests. Adjust `base` if you changed the port.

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

Read `T001` back and check `grossAmountCent=2500` and `unitPriceCent=1250` on the first line. A later price change leaves the original order snapshot intact. Use a fresh demo tenant when repeating the exercise to avoid duplicate order numbers.

**Concurrent payments.** Load and lock the order by tenant and order number inside the transaction. Ask the aggregate to check the amount and state. Endpoints that support explicit payment keys also check `Idempotency-Key` on retries. Persist changes before commit and roll back together on failure. Test isolation with concurrent requests against a real database.

<a id="architecture"></a>

## How order rules, repositories and events fit together

| Responsibility | Entry point | When an order is placed |
| --- | --- | --- |
| Request | [web](ddd4j-web/pom.xml) | The HTTP adapter resolves the tenant, store and items and calls the application service. |
| Application | [CommandBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/CommandBus.java) | Call the service directly or send a command to an executor that coordinates the transaction. |
| Domain | [AggregateRoot](ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java) | The order checks quantities and state and calculates the total from server quotes. |
| Persistence | [Repository](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/Repository.java) | The repository restores the aggregate and saves the order and lines in one transaction. |
| Events | [DomainEventPublisher](ddd4j-core/src/main/java/io/ddd4j/core/ddd/event/DomainEventPublisher.java) | Publish business facts about the order to downstream handlers. |
| Queries | [QueryBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/QueryBus.java) | Query handlers may read business tables directly or use a separately maintained projection. |

### Choose a read and write model

- **State-based repositories** load and save the current aggregate by ID. Use `Query` for filters, pagination and projections.
- **Command query responsibility segregation (CQRS)** separates commands from reads. For asynchronous projections, document the delay before a write becomes visible and provide a rebuild path.
- **Event sourcing** reconstructs past state. Persist the stream in an [EventStore](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/eventstore/EventStore.java) and replay it through [EventSourcingRepository](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/EventSourcingRepository.java). CQRS also works with state-based repositories.

<a id="configuration"></a>

## Configure the runtime and persistence

Choose the framework that starts and closes resources, then bind repositories and transactions to the same data source. The links below open runtime modules and the corresponding sample applications.

| Host | Runtime | Basic sample | Read/write split | Authentication |
| --- | --- | --- | --- | --- |
| Spring | [`spring`](ddd4j-runtime/ddd4j-runtime-spring/pom.xml) | [`spring`](ddd4j-samples/ddd4j-sample-spring/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-spring-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-spring-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-spring-shiro/README.md) |
| Javalin | [`guice`](ddd4j-runtime/ddd4j-runtime-guice/pom.xml) | [`javalin`](ddd4j-samples/ddd4j-sample-javalin/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-javalin-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-javalin-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-javalin-shiro/README.md) |
| Quarkus | [`quarkus`](ddd4j-runtime/ddd4j-runtime-quarkus/pom.xml) | [`quarkus`](ddd4j-samples/ddd4j-sample-quarkus/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-quarkus-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-quarkus-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-quarkus-shiro/README.md) |
| Micronaut | [`micronaut`](ddd4j-runtime/ddd4j-runtime-micronaut/pom.xml) | [`micronaut`](ddd4j-samples/ddd4j-sample-micronaut/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-micronaut-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-micronaut-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-micronaut-shiro/README.md) |
| Vert.x | [`vertx`](ddd4j-runtime/ddd4j-runtime-vertx/pom.xml) | [`vertx`](ddd4j-samples/ddd4j-sample-vertx/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-vertx-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-vertx-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-vertx-shiro/README.md) |
| Helidon MP | [`helidon`](ddd4j-runtime/ddd4j-runtime-helidon/pom.xml) | [`helidon`](ddd4j-samples/ddd4j-sample-helidon/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-helidon-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-helidon-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-helidon-shiro/README.md) |
| Dropwizard | [`dropwizard`](ddd4j-runtime/ddd4j-runtime-dropwizard/pom.xml) | [`dropwizard`](ddd4j-samples/ddd4j-sample-dropwizard/README.md) | [CQRS](ddd4j-samples/ddd4j-sample-dropwizard-cqrs/README.md) | [Sa-Token](ddd4j-samples/ddd4j-sample-dropwizard-satoken/README.md) · [Shiro](ddd4j-samples/ddd4j-sample-dropwizard-shiro/README.md) |

### Select data adapters

Check the [data modules](ddd4j-data/pom.xml) for the combinations available on your branch. Choose independently how to store aggregate state, event history and pending messages.

| Use case | Choices and constraints |
| --- | --- |
| Relational repositories | Use MyBatis or MyBatis-Plus for explicit SQL and mappers. Choose JPA or Panache for entity mapping and session management. |
| Reactive access | With R2DBC, bind the transaction and connection to the subscription. Verify rollback and cleanup on cancellation. |
| Reliable delivery | For cross-process events, persist an outbox entry in the order transaction and publish after commit. Consumers should handle duplicate delivery. |

Catalog samples typically read `CATALOG_JDBC_URL`, `CATALOG_DB_USER` and `CATALOG_DB_PASSWORD` from the environment. Follow the selected sample’s data source and identity instructions. In a deployed service, derive the tenant from a trusted identity, supply credentials through the deployment environment and manage schema migrations separately.

<a id="modules"></a>

## Maven modules

Each link opens a module POM. Names omit the `ddd4j-` prefix.

| Responsibility | Modules |
| --- | --- |
| Model aggregates, repository contracts, domain events and shared types | [core](ddd4j-core/pom.xml) · [annotation](ddd4j-annotation/pom.xml) · [kit](ddd4j-kit/pom.xml) |
| Handle requests, resolve identity and integrate with the host | [web](ddd4j-web/pom.xml) · [auth](ddd4j-auth/pom.xml) · [runtime](ddd4j-runtime/pom.xml) |
| Persist aggregates, cache data and deliver messages | [data](ddd4j-data/pom.xml) · [cache](ddd4j-cache/pom.xml) · [mq](ddd4j-mq/pom.xml) |
| Collect metrics and add extensions | [metrics](ddd4j-metrics/pom.xml) · [extensions](ddd4j-extensions/pom.xml) |
| Check layer boundaries and run samples | [ddd-rules](ddd4j-ddd-rules/pom.xml) · [samples](ddd4j-samples/pom.xml) |
| Align dependencies and build conventions | [bom](ddd4j-bom/pom.xml) · [dependencies](ddd4j-dependencies/pom.xml) · [parent](ddd4j-parent/pom.xml) |

<a id="versions"></a>

## Version selection and compatibility

Choose a [maintenance branch](https://github.com/ddd-4-java/ddd4j/branches) that matches your JDK, framework and persistence APIs. Check the following files on that branch.

| Check | Source | When upgrading |
| --- | --- | --- |
| JDK · Maven | [`pom.xml`](pom.xml) · [Wrapper](.mvn/wrapper/maven-wrapper.properties) | Match `JAVA_HOME` to `java.version` and use the bundled `./mvnw`. |
| BOM | [bom](ddd4j-bom/pom.xml) · [dependencies](ddd4j-dependencies/pom.xml) | Align DDD4J components and check whether the application BOM overrides adapter dependencies. |
| JPA · Web | [data](ddd4j-data/pom.xml) · [web](ddd4j-web/pom.xml) | Check that entity annotations, provider and host use compatible `javax` or `jakarta` namespaces. |
| CQRS | [CommandBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/CommandBus.java) | `execute` returns `R<T>`. Read `getData()` on success and check `getCode()` and `getMsg()` on business failure. |

<a id="build"></a>

## Build and test

Start with command dispatch. This command selects the command bus compatibility test.

```bash
./mvnw -B -ntp -pl :ddd4j-core -am test -Dtest=DefaultCommandBusCompatibilityTest -Dsurefire.failIfNoSpecifiedTests=false
```

Open [DefaultCommandBusCompatibilityTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java). The success case verifies that the original command runs once and returns `order-42`. The conflict case preserves the business error code `409`. Check the test reports in `ddd4j-core/target/surefire-reports/`.

Before a full build, check the [CI workflow](.github/workflows/verify.yml) for the containers, services and Maven repository access your branch requires.

```bash
./mvnw clean verify
```

<a id="docs"></a>

## Documentation and community

- [Architecture](docs/8、ddd4j-Architecture.zh_CN.md)
- [Technical roadmap](docs/5、ddd4j-技术方案与路线.md)
- [Domain model](docs/7、ddd4j-领域模型设计.md) · [Product roadmap](docs/6、ddd4j-产品与版本规划.md) · [Migration guide](REFACTOR_MIGRATION.md)
- [Sample guide](ddd4j-samples/README.md) · [Rust port](docs/DDD4R_MIGRATION.md) · [Dependency maintenance](docs/weekly-dependencies.md)

DDD4J draws on domain-driven design practices by Eric Evans and Vaughn Vernon. Its APIs take inspiration from [ddd-4-java](https://github.com/fuinorg/ddd-4-java) and [cqrs-4-java](https://github.com/fuinorg/cqrs-4-java).

<a id="contributing"></a>

### Contributing

When opening an [issue](https://github.com/ddd-4-java/ddd4j/issues), include the branch, JDK, persistence adapter, reproduction commands and sanitized results. Target the corresponding maintenance branch in your [pull request](https://github.com/ddd-4-java/ddd4j/pulls) and include a regression test.

### License

[Apache License 2.0](LICENSE)
