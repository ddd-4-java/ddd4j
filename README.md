<p align="center">
  <img src="assets/ddd4j-logo-v2.png" alt="DDD4J" width="104">
</p>

<h1 align="center">DDD4J</h1>

<p align="center">
  <strong>用 Java 编写领域模型，在不同框架中复用同一套业务规则。</strong>
</p>

<p align="center">
  <a href="pom.xml"><img src="https://img.shields.io/badge/Java-21-ED8B00" alt="Java 21"></a>
  <a href="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml?query=branch%3Afeature%2F3.0.x"><img src="https://github.com/ddd-4-java/ddd4j/actions/workflows/verify.yml/badge.svg?branch=feature%2F3.0.x" alt="Verify feature/2.0.x"></a>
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

DDD4J 为 Java 应用提供聚合、仓储和领域事件等领域驱动设计（DDD）接口。你可以先用一个应用服务完成下单，再按需引入命令查询职责分离（CQRS）、事件溯源或可靠消息。

**当前分支** · `feature/3.0.x` · JDK 21 · Jackson 3 · [选择版本](#versions)

| 你的目标 | 从这里开始 |
| --- | --- |
| 试用命令总线 | [运行核心测试](#start)，查看订单命令的成功与冲突返回值 |
| 接入已有应用 | [导入 BOM](#maven)，只在领域模块引入核心接口 |
| 使用框架自动装配或启动示例 | [Spring Boot](https://github.com/ddd-4-java/ddd4j-boot) · [Javalin](https://github.com/ddd-4-java/ddd4j-javalin) · [Quarkus](https://github.com/ddd-4-java/ddd4j-quarkus) |

<a id="start"></a>

## 快速开始 · 运行命令总线示例

准备 JDK 21 和可解析 Easy4J 快照的 Maven 配置。仓库自带 Maven 4.0.0-rc-6 Wrapper。在源码根目录运行核心测试，无需启动 Web 应用。

```bash
./mvnw -pl :ddd4j-core -am test
```

构建成功后，打开 [DefaultCommandBusCompatibilityTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java)。跟随 `execute` 调用，查看返回的 `R<T>`。成功用例断言 `getData()` 为 `order-42`，冲突用例断言 `getCode()` 为 `409`。完整结果见 `ddd4j-core/target/surefire-reports/`。

<a id="maven"></a>

## 在已有 Maven 项目中使用

保留现有父 POM，把下面的版本管理和依赖合并到应用的 `pom.xml`。示例使用[当前分支的开发快照](pom.xml)。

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

[ddd4j-bom](ddd4j-bom/pom.xml) 只管理版本。把 `ddd4j-data-mybatisplus` 等实现放在基础设施模块，把 `ddd4j-runtime-spring` 和 `ddd4j-web-webmvc` 放在 Spring MVC 启动模块。需要继承构建插件时可选用 [ddd4j-parent](ddd4j-parent/pom.xml)。

<a id="samples"></a>

## 订单示例 · 同一笔支付重试两次会怎样？

假设顾客买了两件单价 1,250 分的商品。收银端支付 2,500 分后超时，随后用相同的幂等键再次提交。可以按下面的顺序阅读[示例代码](ddd4j-samples/README.md)。

1. **下单**　应用服务在事务中保存订单与行项目快照，订单金额由服务端计算。
2. **确认支付**　[TradeOrder.confirmPayment](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java) 校验状态和金额。相同请求可重试，改成 2,501 分会触发 `TradeOrderStateConflict`。
3. **查询订单**　对照[应用服务](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)与[查询处理器](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/TradeOrderQueryHandler.java)。示例从订单快照重建投影，使用 CQRS 时也可以直接读业务表。

**运行 HTTP 示例**　准备独立的 MySQL 8.0.16+ 空库，通过运行环境传入 `CATALOG_JDBC_URL`、`CATALOG_DB_USER` 和 `CATALOG_DB_PASSWORD`。示例会创建四张业务表。按[启动说明](ddd4j-samples/README.md#启动默认订单示例)选择应用，再用[同一笔订单核对五种实现](ddd4j-samples/README.md#用同一笔订单核对五种实现)。

<a id="3-主要特性"></a>
<a id="5-maven-模块矩阵"></a>
<a id="modules"></a>

## 模块与架构

![DDD4J](assets/ddd4j-architecture-v2.png)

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

[示例矩阵](ddd4j-samples/AGENTS.md#hosts) 展示了普通应用、CQRS、Sa-Token 和 Shiro 的组合。Spring 用户可以比较 [Spring MVC](ddd4j-samples/ddd4j-sample-spring/README.md) 和 [XML 配置的 WAR](ddd4j-samples/AGENTS.md#spring-hosts)。

| 框架 | Maven artifact |
| --- | --- |
| Spring | [`ddd4j-runtime-spring`](ddd4j-runtime/ddd4j-runtime-spring/pom.xml) |
| Javalin (Guice) | [`ddd4j-runtime-guice`](ddd4j-runtime/ddd4j-runtime-guice/pom.xml) |
| Quarkus | [`ddd4j-runtime-quarkus`](ddd4j-runtime/ddd4j-runtime-quarkus/pom.xml) |
| Micronaut | [`ddd4j-runtime-micronaut`](ddd4j-runtime/ddd4j-runtime-micronaut/pom.xml) |
| Vert.x | [`ddd4j-runtime-vertx`](ddd4j-runtime/ddd4j-runtime-vertx/pom.xml) |
| Helidon | [`ddd4j-runtime-helidon`](ddd4j-runtime/ddd4j-runtime-helidon/pom.xml) |
| Dropwizard | [`ddd4j-runtime-dropwizard`](ddd4j-runtime/ddd4j-runtime-dropwizard/pom.xml) |

<a id="versions"></a>

## 版本与迁移

| 分支 | JDK | Maven Wrapper | Jackson | JPA |
| --- | --- | --- | --- | --- |
| [feature/1.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/1.0.x) | 8 | 3.9.16 | 2 | `javax.persistence` |
| [feature/2.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/2.0.x) | 17 | 3.9.16 | 2 | `jakarta.persistence` |
| **[feature/3.0.x](https://github.com/ddd-4-java/ddd4j/tree/feature/3.0.x)** | 21 | 4.0.0-rc-6 | 3 | `jakarta.persistence` |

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
