# Ddd4j — 框架无关的 DDD / CQRS / ES 通用基础层

<p align="center">
  <img src="assets/ddd4j-logo-v2.png" alt="ddd4j logo" width="120" />
</p>

<p align="center">
  <strong>用框架无关的领域契约，把业务模型、命令、事件、投影与可靠投递连成一条可演进的 Java 路径。</strong><br>
  面向 DDD、CQRS、Event Sourcing、多框架运行时与生产级消息交付的通用基础层。
</p>

<p align="center">
  <img src="assets/ddd4j-hero-v2.png" alt="ddd4j: DDD、CQRS、事件溯源与可靠消息投递" width="100%" />
</p>

<p align="center">
  <a href="README.en.md">English</a> ·
  <a href="ddd4j-samples/README.md">示例工程</a> ·
  <a href="REFACTOR_MIGRATION.md">接入与迁移</a> ·
  <a href="docs/8、ddd4j-Architecture.zh_CN.md">系统架构</a> ·
  <a href="docs/5、ddd4j-技术方案与路线.md">技术方案</a> ·
  <a href="docs/superpowers/plans/2026-09-10-mq-startup-lifecycle.md">MQ 启动生命周期</a>
</p>

> **Ddd4j** 是一个 **不与任何具体容器框架强绑定**的 DDD
> 项目脚手架，为 [ddd4j-boot](https://github.com/ddd-4-java/ddd4j-boot)
> （Spring
>
Boot）、[ddd4j-quarkus](https://github.com/ddd-4-java/ddd4j-quarkus)、[ddd4j-javalin](https://github.com/ddd-4-java/ddd4j-javalin)
> 以及 Vert.x、Helidon、Dropwizard、Micronaut、Guice 等运行时提供 **同一套纯净、可复用的领域层基础**。
>
> 领域驱动设计、命令查询职责分离（CQRS）和事件溯源（Event Sourcing）的抽象层全部由 `ddd4j-core` **自研实现**，
> 遵循 Eric Evans 与 Vaughn Vernon 的 DDD 经典理论；API 形态参考了
> [ddd-4-java](https://github.com/fuinorg/ddd-4-java) 与 [cqrs-4-java](https://github.com/fuinorg/cqrs-4-java)
> （参考来源，不依赖）。
>
> Rust 语义移植与 82 项兼容矩阵见 [ddd4r 迁移入口](./docs/DDD4R_MIGRATION.md)。

---

## 1. 核心定位

| 维度         | 定位                                                                                                                                                                                                        |
|:-------------|:------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **本质**     | 框架无关的 DDD / CQRS / ES 通用基础层（非 Spring Boot 应用本身）                                                                                                                                            |
| **运行时**   | Java 8（1.0.x）/ Java 17（2.0.x）/ Java 21（3.0.x）三轨并行                                                                                                                                                 |
| **消费方**   | `ddd4j-boot`（Spring Boot）· `ddd4j-quarkus`（Quarkus）· `ddd4j-javalin` · 自研 Vert.x / Helidon / Micronaut / Dropwizard / Guice 业务工程                                                                  |
| **底层依赖** | 零第三方 DDD 框架依赖；DDD / CQRS / ES 抽象全部由 `ddd4j-core` 自研                                                                                                                                         |
| **铁律**     | core / annotation / mq-core 等基础契约层 **零** `@AutoConfiguration` · **零** `spring.factories` · **零** starter；Spring / Web / Auth / Extensions 等适配层只保留显式 `@Configuration` / `@Component` 胶水 |

## 2. 一眼看懂

<p align="center">
  <img src="assets/ddd4j-architecture-v2.png" alt="ddd4j：命令、聚合、事件存储、读模型、Outbox 与消息客户端的可靠运行时链路" width="100%" />
</p>

> 默认 DDD 应用可直接通过应用服务调用聚合和仓储。
> 启用事件溯源和独立读模型时，可采用 `Command → Aggregate → Event Store → Projection / Query View`。
> 需要可靠消息投递时，事件与业务写在同一事务中进入 Outbox，由 Dispatcher 发布。

### 2.1 三层架构分离

```
┌─────────────────────────────────────────────────────────────────────┐
│ 第一层 · 业务应用层（用户项目）                                       │
│   用户的 Spring Boot / Quarkus / Javalin / Micronaut / Vert.x 工程       │
└──────────────────────────┬──────────────────────────────────────────┘
                           │  引入对应框架脚手架
                           ▼
┌─────────────────────────────────────────────────────────────────────┐
│ 第二层 · 具体框架脚手架（自动装配 / 胶水代码）                          │
│   ddd4j-boot / ddd4j-quarkus / ddd4j-javalin / 自研 Vert.x 适配      │
│   含：@AutoConfiguration · starter · Bean 注册 · 拦截器 · 异常处理    │
└──────────────────────────┬──────────────────────────────────────────┘
                           │  依赖（基础契约层零自动装配、零 starter）
                           ▼
┌─────────────────────────────────────────────────────────────────────┐
│ 第三层 · ddd4j 通用基础层（本仓库）                                    │
│   纯 Java 契约 / SPI / 抽象基类 / DDD 构建块 / ArchUnit 规则           │
└──────────────────────────┬──────────────────────────────────────────┘
           ┌───────────────┼───────────────┐
           ▼               ▼               ▼
        DDD 构建块       CQRS 抽象       ES 抽象
       (ddd4j-core)   (ddd4j-core)   (ddd4j-core)
```

## 3. 主要特性

- ✅ **框架无关**：核心契约层零 Spring / MyBatis / Servlet import，可同时被 Spring Boot / Quarkus / Javalin / Micronaut /
  Vert.x / Helidon / Dropwizard / Guice 复用
- ✅ **DDD 战术模式**：提供普通充血模型 `AggregateRoot` / `Repository<M, ID>`（对齐 MyBatis-Plus `BaseMapper`），并由
  `ddd4j-core` 自研提供 ES 轨道 `EventSourcingRepository` / `DomainEvent` / `EventStore`
- ✅ **CQRS 命令查询分离**：基于 `ddd4j-core` 自研抽象，提供 `Command` / `View` / `ProjectionPosition` 等 SPI
- ✅ **事件溯源（ES）**：聚合根状态通过事件流重建，支持时间旅行和完整审计
- ✅ **三轨 DDD 模型**：兼容轻量 `PO / Query` 快速 CRUD 轨道 + `AggregateRoot / Repository` 普通充血模型轨道 +
  `ddd4j-core` 自研 CQRS / ES 轨道
- ✅ **Lambda 充血查询**：`Query<T>` 支持 Lambda 类型安全条件构建（`eq` / `like` / `in` / `between` / `orderByDesc` 等），三
  ORM 模块各自实现
- ✅ **三组核心 SPI**：`DomainEventPublisher`（进程内事件）· `MQEventPublisher`（跨进程消息）· `Repository<M, ID>`
  （统一领域仓储，对齐 BaseMapper）
- ✅ **MQ 统一抽象**：保留 `ddd4j-mq-core` 纯 Java SPI + `ddd4j-mq-spring` 桥接，以及 Kafka / RabbitMQ / RocketMQ / Redis
  Stream / NATS / Pulsar / ActiveMQ / MQTT / ONS / SQS / TDMQ / Disruptor 等 12 个实现
- ✅ **多框架运行时绑定**：`ddd4j-runtime` 聚合 Spring / Guice（配套 Javalin）/ Quarkus / Micronaut / Helidon / Vert.x /
  Dropwizard。
  `ddd4j-runtime-testkit` 提供共享测试支持，Web 接入由对应的 `ddd4j-web-*` 模块提供。
- ✅ **ArchUnit 编译期守护**：9 条架构边界规则，CI 阶段强制执行分层纪律
- ✅ **COLA / Clean Architecture 支持**：注解驱动的架构规范检查
- ✅ **MQ 启动生命周期（2026-09 新增）**：LIFO 资源关闭 + checkpoint / rollback + 启动状态机 NEW / STARTING / READY /
  DEGRADED / FAILED / STOPPED，必选 listener 失败阻断启动，可选失败进入 DEGRADED

## 4. 三轨版本策略

ddd4j 维护 **三条 JDK 发布线**。跨线一致性以各分支当前提交的验证结果为准。

| 主线              |  JDK   |     Maven      |            Jackson            |          JPA 命名空间           | 角色                       |
|:------------------|:------:|:--------------:|:-----------------------------:|:-------------------------------:|:---------------------------|
| **feature/1.0.x** | **8**  |   **3.9.16**   |           Jackson 2           |       `javax.persistence`       | 生产在用 + 三线治理中枢    |
| **feature/2.0.x** | **17** |   **3.9.16**   |           Jackson 2           | `jakarta.persistence`（迁移中） | 生产主力线                 |
| **feature/3.0.x** | **21** | **4.0.0-rc-6** | **Jackson 3 / tools.jackson** |          完全 jakarta           | 前瞻线（JDK 21 + Maven 4） |

> **三线对齐约束**：2.0.x ↔ 3.0.x 在 2026-09-09 严格结构 / Class / 公开 API / CodeGraph 签名门禁中 **全部 0 差异**
> ；1.0.x ↔ 2.0.x 因 JDK8 字节码 / Helidon 缺失保留 19 处公开 API 差异 + 231 处方法体差异（详见 [
`docs/superpowers/reports/2026-09-09-three-line-source-parity-audit.md`](docs/superpowers/historical-evidence-index.md)）。

## 5. Maven 模块矩阵

| 模块                 | 角色                | 关键产物                                                                                                                                   |
|:---------------------|:--------------------|:-------------------------------------------------------------------------------------------------------------------------------------------|
| `ddd4j-bom`          | BOM 版本管理        | 外部项目引用统一版本                                                                                                                       |
| `ddd4j-dependencies` | 第三方依赖集中管理  | Spring 6.x / Jackson 2.22 / Reactor 等                                                                                                     |
| `ddd4j-annotation`   | DDD 注解 + API 注解 | `@DomainEntity` `@DomainService` `@ApplicationService` `@DomainRepository`                                                                 |
| `ddd4j-core`         | **纯 Java 契约层**  | `AggregateRoot` `Repository<M,ID>` `Query<T>`（Lambda 充血查询）`Page` `R` `DomainEvent` `EventSourcingRepository` `SFunction` `LambdaKit` |
| `ddd4j-kit`          | 工具箱              | 继承式增强 Hutool，Cache / Lang / Web 工具                                                                                                 |
| `ddd4j-ddd-rules`    | DDD 架构规范检查    | `CleanDDDLayerRules` `ColaDDDLayerRules`（ArchUnit）                                                                                       |
| `ddd4j-data`         | 数据层抽象          | 五套聚合仓储、事件及消息存储 + 加密 / 数据权限 / 外部服务 / 日志                                                                           |
| `ddd4j-mq`           | 消息队列抽象        | `MQBrokerAdapter` SPI + Spring 桥接 + 12 个 Broker 实现                                                                                    |
| `ddd4j-web`          | Web 层抽象          | WebMVC / WebFlux / Javalin / Quarkus / Vert.x / Micronaut / Helidon / Dropwizard 适配                                                      |
| `ddd4j-auth`         | 认证授权抽象        | `Subject` SPI + Sa-Token / Security / Shiro 实现                                                                                           |
| `ddd4j-cache`        | 缓存抽象            | 缓存 SPI 及实现                                                                                                                            |
| `ddd4j-runtime`      | 多框架运行时绑定    | Spring / Guice / Quarkus / Micronaut / Helidon / Vert.x / Dropwizard，加共享测试支持 testkit                                               |
| `ddd4j-extensions`   | 跨领域扩展          | akka / excel / jackson / license / monitor / pf4j / qlexpress                                                                              |
| `ddd4j-parent`       | Maven 父 POM        | 编译 / 打包 / 发布规则                                                                                                                     |
| `ddd4j-samples`      | 示例工程            | 七种运行时各有普通、CQRS、Sa-Token、Shiro 示例，共 28 个独立应用                                                            |

## 6. 模块结构树

```
|--ddd4j                                  # 通用基础层（基础契约层零 starter，零自动装配）
|----ddd4j-bom                            # BOM 依赖管理
|----ddd4j-dependencies                   # 公共依赖集中管理
|----ddd4j-annotation                     # DDD 注解层（@DomainEntity 等）
|----ddd4j-core                           # 核心契约层（纯 Java）
|----ddd4j-kit                            # 工具箱
|----ddd4j-ddd-rules
|------ddd4j-ddd-rules-clean              # Clean Architecture 规则
|------ddd4j-ddd-rules-cola               # COLA 菱形架构规则
|----ddd4j-data                           # 数据抽象（五套聚合仓储、事件及消息存储）
|------ddd4j-data-mybatisplus              # MyBatis-Plus 实现
|------ddd4j-data-mybatis                 # 纯 MyBatis 实现
|------ddd4j-data-jpa                     # JPA Criteria 实现
|------ddd4j-data-panache                 # Quarkus Panache 实现
|------ddd4j-data-r2dbc                   # 响应式业务仓储
|------ddd4j-data-crypto                  # 加解密策略
|------ddd4j-data-external                # 外部服务
|------ddd4j-data-logs                    # API 操作日志
|------ddd4j-data-event-store-*           # 事件存储及投影检查点
|------ddd4j-data-mq-store-*              # Inbox 与 Outbox
|----ddd4j-mq                             # 消息队列抽象
|------ddd4j-mq-core                      # 纯 Java MQ SPI
|------ddd4j-mq-spring                    # Spring Messaging 桥接
|------ddd4j-mq-{kafka,rabbitmq,rocketmq,redis-stream,nats,pulsar,activemq,mqtt,mqtt-mica,ons,sqs,tdmq,disruptor}
|----ddd4j-web                            # Web 抽象
|------ddd4j-web-{webmvc,webflux,javalin,quarkus,vertx,micronaut,helidon,dropwizard,core,testkit}
|----ddd4j-auth                           # 认证 / 授权
|------ddd4j-auth-{spring,satoken,security,shiro,datascope,license}
|----ddd4j-cache                          # 缓存抽象
|----ddd4j-runtime                         # 多框架运行时
|------ddd4j-runtime-{spring,quarkus,guice,micronaut,vertx,helidon,dropwizard,testkit}
|----ddd4j-extensions                     # 跨领域扩展
|------ddd4j-extension-{akka,excel,jackson,license,monitor,pf4j,qlexpress,qrcode,otel}
|----ddd4j-parent                         # 父 POM
|----ddd4j-samples                        # 示例工程
|--------ddd4j-sample-{order-*,javalin,javalin-cqrs,quarkus,quarkus-cqrs,quarkus-satoken,
|                          quarkus-shiro,javalin-satoken,javalin-shiro,micronaut,
|                          micronaut-cqrs,vertx,vertx-cqrs,helidon,helidon-cqrs,
|                          dropwizard,dropwizard-cqrs}
```

文件校验与数据权限约束直接使用 Easy4j。依赖及配置见 [Easy4j 校验接入](docs/reference/easy4j-validation.md)。

## 7. 多框架运行时绑定

| 框架        | 运行时绑定                 | DI 容器              | 事件发布                | Web 框架             |
|:------------|:---------------------------|:---------------------|:------------------------|:---------------------|
| Spring      | `ddd4j-runtime-spring`     | `ApplicationContext` | `AppCtx.publishEvent()` | Spring MVC / WebFlux |
| Quarkus     | `ddd4j-runtime-quarkus`    | Arc (CDI)            | `Event<T>.fire()`       | RESTEasy / JAX-RS    |
| Javalin     | `ddd4j-runtime-guice`      | Guice Injector       | `EventBus.post()`       | Javalin              |
| Micronaut   | `ddd4j-runtime-micronaut`  | Micronaut Context    | `publishEvent()`        | Micronaut HTTP       |
| Vert.x      | `ddd4j-runtime-vertx`      | 显式 Runtime         | Vert.x EventBus         | Vert.x Web           |
| Helidon     | `ddd4j-runtime-helidon`    | CDI / BeanManager    | CDI Event               | Helidon WebServer    |
| Dropwizard  | `ddd4j-runtime-dropwizard` | 显式 Bundle          | Listener 集合           | Jersey               |

需要 CQRS 时，使用上表对应的运行时。命令总线和投影装配由所选 runtime 提供，持久化实现按需从 `ddd4j-data` 引入。普通订单示例的应用服务通过事务端口使用仓储。[Spring MVC 默认入口](ddd4j-samples/ddd4j-sample-spring/README.md) 无需登录，使用 Spring Framework 和 JPA。四个 XML 配置的 WAR 见 [Spring 宿主对照](ddd4j-samples/AGENTS.md#spring-hosts)。各平台用法见[示例总览](ddd4j-samples/README.md)。

## 8. ArchUnit 架构边界守护

ddd4j 在 CI 测试阶段验证核心边界。商品交易示例还对编译后的业务类执行 COLA 规则，并用反向依赖夹具验证拦截。

| 规则                             | 说明                                                     |
|:---------------------------------|:---------------------------------------------------------|
| `no_autoconfiguration_in_ddd4j`  | ddd4j 全模块不得包含 `@AutoConfiguration`                |
| `no_spring_in_core_modules`      | core / kit / annotation 不得依赖 `org.springframework.*` |
| `no_spring_messaging_in_mq_core` | mq-core 不得依赖 `org.springframework.messaging.*`       |
| `no_spring_factories_in_core`    | core 不得引用 `AutoConfiguration.imports`                |
| `no_hutool_all_in_core`          | core 不得依赖 hutool 全量包                              |
| `core_no_mybatis`                | core 不得依赖 `com.baomidou.*`                           |
| `core_no_servlet`                | core 不得依赖 `jakarta.servlet.*`                        |
| `core_no_validator`              | core 不得依赖 `org.hibernate.validator.*`                |
| `core_no_aspectj`                | core 不得依赖 `org.aspectj.*`                            |

## 9. 使用说明

### 9.1 通过 BOM 引入（推荐）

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
```

```xml
<dependencies>
    <!-- 核心契约（必选） -->
    <dependency>
        <groupId>io.ddd4j</groupId>
        <artifactId>ddd4j-core</artifactId>
    </dependency>
    <!-- 数据层（按需） -->
    <dependency>
        <groupId>io.ddd4j</groupId>
        <artifactId>ddd4j-data-mybatisplus</artifactId>
    </dependency>
    <!-- Web 层（按需） -->
    <dependency>
        <groupId>io.ddd4j</groupId>
        <artifactId>ddd4j-web-webmvc</artifactId>
    </dependency>
    <!-- 运行时绑定（按需） -->
    <dependency>
        <groupId>io.ddd4j</groupId>
        <artifactId>ddd4j-runtime-spring</artifactId>
    </dependency>
</dependencies>
```

### 9.2 运行四表商品交易

从 [示例启动说明](ddd4j-samples/README.md#启动默认订单示例) 选择框架，准备专用 MySQL 库和三个 `CATALOG_*`
环境变量。示例自动初始化商品与订单四表。按启动说明执行 HTTP 验证，可检查建档、下单、金额校验、履约和租户隔离。

新业务从商品交易主链开始。应用服务显式使用领域仓储，在一个事务内写入聚合与明细。需要命令路由时，使用 `CommandExecutor`
和各框架提供的 `CommandBus`，返回值统一为 `R<T>`。读用例以普通查询对象交给 `QueryHandler` 或 `QueryBus`
。参见 [商品交易应用代码](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)。

### 9.3 选择持久化能力

`feature/2.0.x` 为三类存储提供相同的五个后缀。以 MyBatis-Plus 为例，业务表用 `ddd4j-data-mybatisplus`，需要按事件重建聚合时再选
`ddd4j-data-event-store-mybatisplus`，需要与业务同事务投递消息时选 `ddd4j-data-mq-store-mybatisplus`
。事件流与消息存储可独立使用。详见[事务边界](ddd4j-data/AGENTS.md)和[旧坐标与数据迁移](REFACTOR_MIGRATION.md#mq-store-2x)。

`Repository<M, ID>` 要求实现 `findById` 和 `save`。批量、分页和条件写入由具体实现决定。业务端口只声明用例需要的方法。需要动态
Lambda 条件时再使用持久化 `Query<M>`，需要访问 PO 字段时限定在 `withPO(...)` 作用域。Active Record 入口与仓储注册表适用于明确选择该用法的项目。

事件重放使用 `EventStore` 和 `EventSourcingRepository`。使用 `AsyncEventStore` 或响应式投影方法时，请显式引入
Reactor，R2DBC 适配器已经声明该依赖。商品交易的示例投影从订单快照重建，事件流重放和 MQ 投递分别由组件测试验收。

### 9.4 业务项目继承父 POM

```xml
<parent>
    <groupId>io.ddd4j</groupId>
    <artifactId>ddd4j-parent</artifactId>
    <version>${revision}</version>
    <relativePath>../ddd4j-parent/pom.xml</relativePath>
</parent>
```

## 10. DDD 分层目录结构（业务项目参考）

业务项目建议采用 **COLA V5 架构**（菱形架构），依赖方向：`adapter` → `app` → `domain` ← `infrastructure`

```
order-service/
├─ src/main/java/com/example/order/
│  ├─ adapter/        # 适配层（Web / MQ / RPC 入口）
│  │  ├─ web/OrderController.java
│  │  └─ mq/OrderEventListener.java
│  ├─ client/         # 接口层（对外 API + DTO）
│  │  ├─ api/OrderServiceI.java
│  │  └─ dto/command/CreateOrderCmd.java
│  ├─ app/            # 应用层（用例编排 + 事务边界）
│  │  ├─ executor/CreateOrderCmdExe.java
│  │  └─ service/OrderServiceImpl.java
│  ├─ domain/         # 领域层（核心，零外部依赖）
│  │  ├─ model/entity/Order.java
│  │  ├─ service/OrderDomainService.java
│  │  ├─ gateway/OrderGateway.java
│  │  └─ event/OrderCreatedEvent.java
│  └─ infrastructure/ # 基础设施层（技术实现）
│     ├─ persistence/mapper/OrderMapper.java
│     ├─ gatewayimpl/OrderGatewayImpl.java
│     └─ mq/RocketMQProducer.java
└─ pom.xml
```

## 11. 文档与方案

| 文档                                                                                                                                                 | 说明                                                           |
|:-----------------------------------------------------------------------------------------------------------------------------------------------------|:---------------------------------------------------------------|
| [8、ddd4j-Architecture.zh_CN.md](./docs/8、ddd4j-Architecture.zh_CN.md)                                                                              | 系统架构设计（分层、运行时、依赖、安全、部署）                 |
| [5、ddd4j-技术方案与路线.md](./docs/5、ddd4j-技术方案与路线.md)                                                                                      | 当前进行中的 MQ 启动生命周期 + License Gate Hardening 技术方案 |
| [6、ddd4j-产品与版本规划.md](./docs/6、ddd4j-产品与版本规划.md)                                                                                      | **三轨版本治理 · 升级路径 · 技术兼容性矩阵 · 支持窗口**        |
| [7、ddd4j-领域模型设计.md](./docs/7、ddd4j-领域模型设计.md)                                                                                          | 限界上下文、聚合、事件契约                                     |
| [1.0.x/8、ddd4j-1.0.x-Architecture.zh_CN.md](./docs/8、ddd4j-1.0.x-Architecture.zh_CN.md)                                                            | 1.0.x 版本级架构与三线差异表                                   |
| [docs/superpowers/specs/2026-07-15-current-source-architecture-design.md](./docs/superpowers/specs/2026-07-15-current-source-architecture-design.md) | 当前源码架构导览（CodeGraph）                                  |
| [docs/superpowers/specs/2026-06-29-ddd4j-boundary-rules-design.md](./docs/superpowers/specs/2026-06-29-ddd4j-boundary-rules-design.md)               | 架构边界规范                                                   |
| [docs/superpowers/reports/2026-09-09-three-line-source-parity-audit.md](./docs/superpowers/historical-evidence-index.md)                             | 三线严格审计报告                                               |
| [docs/ddd/DDD%20思维导图.md](./docs/ddd/DDD%20思维导图.md)                                                                                           | DDD 战略+战术设计知识体系                                      |
| [docs/ddd/CQRS%20思维导图.md](./docs/ddd/CQRS%20思维导图.md)                                                                                         | CQRS 核心概念                                                  |

---

**文档版本**：V1.0.0 · **最后更新**：2026-09-18 · **文档状态**：✅ 待评审

## CQRS 命令调用迁移

`CommandBus.execute(command)` 返回 `io.ddd4j.core.api.R<T>`。成功时从 `getData()` 取得数据，业务失败时通过 `getCode()` 和
`getMsg()` 读取原因。升级调用方需重新编译。

原 `ddd4j-data-cqrs-*` 和框架投影适配器由相应的 `ddd4j-runtime-*` 工件提供。Javalin 使用 `ddd4j-runtime-guice`
。持久化投影检查点由对应的 `ddd4j-data-event-store-*` 工件提供，Spring Data JPA 仓储由 `ddd4j-runtime-spring` 提供。
