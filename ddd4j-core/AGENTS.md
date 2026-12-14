# ddd4j-core：领域模型、模块协作与维护边界

## 一、Core 要解决什么问题

一笔订单可以由 Spring 应用接收，也可以由 Javalin 应用接收。“已经确认的订单再次支付怎么办”“折扣后应付多少”应当由同一个业务聚合回答。如果答案分别写在
Controller、消息监听器和 Mapper 里，每增加一种入口，就多了一套可能相互矛盾的交易规则。DDD4J 让业务方用 Java
表达自己的模型，把所有接入方式汇到同一个领域行为上。

**Core 承担两项职责。给业务方一套可以表达模型的构件，并实现各运行时应当共享的行为。**
业务方定义自己的限界上下文、实体身份、聚合边界、状态转换和领域事件。Core 提供 `AggregateRoot<ID>`、`Repository<M, ID>`、
`DomainEvent`
等构件，也实现命令路由、历史重放、投影推进与上下文查找。这样，换掉容器时仍能复用业务判断，换掉数据库时仍能依据同一契约判断版本冲突。仓储的事务范围、调度线程、消息确认由接入的实现兑现。[项目定位](../README.md) · [多运行时设计决策](../docs/adr/0003-multi-runtime-strategy.md)

### 一个概念由谁定义

| 问题                   | 业务应用回答                                                     | Core 提供                                    | 外层模块兑现                                                  |
|------------------------|------------------------------------------------------------------|----------------------------------------------|---------------------------------------------------------------|
| 谁可以改变订单状态？   | 订单聚合定义合法转换，应用服务组织一次用例                       | 实体身份、聚合及待提交事件的生命周期         | Web 或 MQ 接收请求，运行时接入执行器                          |
| 什么是一张完整订单？   | 业务仓储端口以订单为单位，声明按订单号读取、加锁等业务需要的操作 | 通用仓储契约、领域与持久化对象的映射接口     | JDBC、JPA、MyBatis 等实现决定查几张表、如何加锁和提交         |
| 刚才发生了什么？       | 业务事件用过去发生的事实命名，如“订单支付已确认”                 | 事件身份、实体路径、因果关系、登记和回放语义 | 运行时发布进程内通知，需跨进程时由集成事件映射和 MQ 协议接手  |
| 查询端现在能看见什么？ | 应用选择直接读已提交状态，或定义供查询使用的视图                 | 查询分派、投影视图、读取位置和提交协议       | reader 提供来源，存储适配器保存视图与位置，运行时安排何时执行 |

Core 的“通用”有具体边界。订单金额不能进入 Core，因为只有交易领域知道金额的业务含义。事件追加失败时保留待提交事件应进入 Core
的共享仓储算法，因为每个聚合都需要这个重试语义。JPA 如何锁检查点归数据适配器，因为它须使用数据库事务。修改前先回答：
**要改变的是领域规则、跨实现契约，还是某个技术实现？**

### 按业务需要选择建模方式

| 业务需要                                                 | 可以选的路径                                                                  | 谁是状态的权威来源                                                          |
|----------------------------------------------------------|-------------------------------------------------------------------------------|-----------------------------------------------------------------------------|
| 维护配置、字典等简单记录                                 | 轻量 PO、Mapper 和条件查询，直接完成 CRUD                                     | 数据表中的当前记录                                                          |
| 一次操作需要守住状态、金额或子实体的一致性               | 应用服务调用充血聚合，由业务仓储保存和恢复聚合                                | 经聚合校验并由仓储持久化的当前状态                                          |
| 写规则与查询视图需要独立演进，或业务要求恢复任一历史版本 | 按需采用 CQRS 分开命令和查询。需要从历史事实恢复聚合时，再选用 Event Sourcing | CQRS 的写侧可继续使用状态表。采用 ES 时，按版本追加的事件流成为聚合恢复依据 |

这三条路径可以在一个应用的不同业务能力中并存。普通聚合也可以产生领域事件，CQRS 也可以从状态表重建视图。判断是否采用 ES，要看
**重启后靠什么恢复聚合**。轻量 PO 查询遵循所选 ORM 的模型。Core 的富查询 `Query<M extends AggregateRoot<?>>`
则面向聚合，通过属性引用描述条件。这一区分决定了某个查询扩展应该放在 Core 还是
ORM。[项目的三种建模方式](../README.md#3-主要特性) · [Query](src/main/java/io/ddd4j/core/cqrs/query/Query.java) · [EventSourcingRepository](src/main/java/io/ddd4j/core/ddd/repository/EventSourcingRepository.java)

## 二、Core 内部怎样组成一个可用模型

| 协作关系                                 | 维护者需要知道的设计决定                                                                                                                                                                                                                                                                                                                                                                        |
|------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `ddd/model` ↔ `ddd/event`                | 实体以身份识别，聚合是领域行为入口。业务可以先执行状态转换再 `registerEvent`，也可以用 `apply` 让事件处理器执行状态转换。回放使用同一处理路径，但不会把历史事实重新排入待提交列表。[AggregateRoot](src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java) · [DomainEvent](src/main/java/io/ddd4j/core/ddd/event/DomainEvent.java)                                                            |
| `ddd/repository` ↔ `cqrs/query`          | 业务通过聚合和查询表达存取意图。`Query.list()/page()` 通过仓储执行，条件携带领域属性或持久化属性的归属。能够接收 PO、解释列名、执行 SQL 的是实际适配器。[Repository](src/main/java/io/ddd4j/core/ddd/repository/Repository.java) · [PropertyRef](src/main/java/io/ddd4j/core/cqrs/query/PropertyRef.java) · [DomainObjectMapper](src/main/java/io/ddd4j/core/ddd/model/DomainObjectMapper.java) |
| `cqrs/command` ↔ 应用执行器              | 命令表达“希望发生什么”。Core 根据命令类型找到执行器，执行器再调用应用服务和聚合。业务失败的返回值与抛出的异常具有不同含义，Core 保留这个区别供外层处理。[DefaultCommandBus](src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java) · [命令分派决策](../docs/adr/0004-command-bus-design.md)                                                                                           |
| `ddd/repository` ↔ `cqrs/eventstore`     | 采用 ES 时，仓储负责创建聚合、重放事件、记住加载的版本，EventStore 负责按期望版本追加和按位置读取。物理存储可以替换，两个写入者对同一旧版本的竞争仍必须有清晰结果。[DefaultEventSourcingRepository](src/main/java/io/ddd4j/core/ddd/repository/DefaultEventSourcingRepository.java) · [EventStore](src/main/java/io/ddd4j/core/cqrs/eventstore/EventStore.java)                                 |
| `cqrs/readmodel` ↔ 事件源与读侧存储      | `ProjectionRunner` 的输入是 `EventChunkReader`，输出经视图处理及位置更新；reader 可以适配不同来源。调度、读取、处理、提交各有入口，Core 集中维护“处理到哪里”的算法。[ProjectionRunner](src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java) · [ProjectionCommitter](src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionCommitter.java)                                           |
| `context` ↔ `subject`、`i18n` 及核心 SPI | 业务代码通过类型化契约取得当前主体、语言提供器或事件发布器。运行时安装默认服务，请求可在受控作用域中覆盖它们，这使同一应用服务能被 HTTP、消息或测试入口调用。[Contexts](src/main/java/io/ddd4j/core/context/Contexts.java) · [SpiRegistrationScope](src/main/java/io/ddd4j/core/context/SpiRegistrationScope.java)                                                                              |

`api`、`exception` 提供共同的结果和失败表达，`cache`、`health` 定义可选技术能力，`cqrs/uow`、`cqrs/saga`
提供用例协调。它们支持领域和应用层，但业务聚合无需为了使用 DDD 同时接入缓存、消息、投影或 Saga。

## 三、Core 与仓库其他模块怎样配合

### 构建时，谁编译依赖谁

图中 **箭头从声明依赖的工件指向被依赖的工件**。选取有代表性的工件，使直接依赖和间接使用的区别可见。聚合目录下各子工件的依赖以自身
POM 为准。

```mermaid
flowchart RL
    Runtime["ddd4j-runtime-spring 等运行时"] --> Core["ddd4j-core"]
    Data["ddd4j-data-event-store-jpa"] --> Core
    Order["ddd4j-sample-order-domain"] --> Core
    Metrics["ddd4j-metrics"] --> Core
    Web["ddd4j-web-core"] --> Core
    Delivery["ddd4j-data-mq-store-jpa"] --> MQ["ddd4j-mq-core"]
    MQ --> Core
    Core --> Annotation["ddd4j-annotation"]
    Core --> Kit["ddd4j-kit"]
```

Core 自己使用 `annotation` 的领域元数据和 `kit` 的通用工具。例如 `DomainModelInfo` 读取 `@DomainField` 来描述模型映射。Core
的 POM 还声明了 Jackson、Commons Lang、TransmittableThreadLocal，Reactor 为可选依赖。框架隔离保护的是业务和核心算法免于依赖
Spring、MyBatis、Servlet 等技术栈。DDD/CQRS/ES
核心由本项目实现，参考资料与运行依赖分别管理。[DomainModelInfo](src/main/java/io/ddd4j/core/ddd/model/metadata/DomainModelInfo.java) · [Core POM](pom.xml) · [依赖边界门禁](src/test/java/io/ddd4j/core/arch/CoreIndependenceTest.java) · [自研决策](../docs/adr/0001-no-fork-strategy.md)

### 运行时，Core 怎样用到具体实现

最能说明依赖方向的是投影提交。Core 里的 `ProjectionRunner` 只认识 `ProjectionCommitter`。应用装入 JPA 实现后， **运行调用从
Core 到达 JPA，编译依赖仍从 JPA 指向 Core**。JPA 取得 runner 传入的视图工作，在事务中检查旧位置、执行工作、条件更新检查点。若没有装入
committer，runner
会先处理视图再单独推进位置。两个应用使用同一款数据库，实际装配不同，也可能具有不同的原子性保证。[ProjectionRunner](src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java) · [ProjectionCommitter](src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionCommitter.java) · [JpaProjectionCommitter](../ddd4j-data/ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitter.java)

| 模块或模块族                                                                                                            | 与 Core 在哪里交接                                                                                                              | 应落在本模块族的变化                                                                                                                                                                                                                                                                                                                                                                                       |
|-------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [runtime](../ddd4j-runtime/AGENTS.md)                                                                                   | Spring、Guice、Quarkus、Micronaut、Vert.x、Helidon、Dropwizard 接入核心命令、事件、上下文和调度契约。Javalin 使用 Guice 侧接线  | 容器怎样发现执行器、发布原生事件、建立事务代理及取消任务。Spring 的命令入口用事务代理包装共享分派器；Guice 事件发布器把领域事件送到其事件总线。[SpringCommandBus](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/command/SpringCommandBus.java) · [GuiceDomainEventPublisher](../ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/event/GuiceDomainEventPublisher.java) |
| [data](../ddd4j-data/AGENTS.md)                                                                                         | 普通仓储存取聚合，事件仓储追加并读取历史，投影仓储保存检查点。三者可用同一数据源，各有事务职责                                  | 字段映射、锁、SQL 方言、批量追加和连接生命周期。数据库专属能力首先在对应的 JPA、MyBatis、MyBatis-Plus、Panache、R2DBC 等适配器落地                                                                                                                                                                                                                                                                         |
| [web](../ddd4j-web/AGENTS.md) 与 [auth](../ddd4j-auth/AGENTS.md)                                                        | Web 从原生请求建立上下文并写回 HTTP 响应，认证适配器提供身份与权限。应用通过 Core 的主体接口读取当前人                          | 请求头、过滤器顺序、token 验证、会话、401/403 映射。业务聚合只接收执行规则所需要的用户或租户信息                                                                                                                                                                                                                                                                                                           |
| [mq](../ddd4j-mq/AGENTS.md)                                                                                             | 领域内发生的事实，经明确映射可成为跨进程的版本化集成事件。信封、outbox/inbox、派发和 broker 确认由 MQ 相应工件承担              | 对外事件兼容、重复投递、重试和确认。普通 `DomainEventPublisher.publish` 成功本身没有声明这些交付保证。[IntegrationEventEnvelope](../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/IntegrationEventEnvelope.java) · [可靠投递决策](../docs/adr/0007-integration-event-delivery-and-projection-commit.md)                                                                                     |
| [cache](../ddd4j-cache/AGENTS.md)、[metrics](../ddd4j-metrics/AGENTS.md) 与 [extensions](../ddd4j-extensions/AGENTS.md) | Cache 实现核心缓存契约，Metrics 将 `ProjectionMetrics` 回调转成 OpenTelemetry 指标，各扩展按能力选择依赖                        | 缓存后端的原子操作、观测 SDK、Excel 等独立集成。增加观测方式不需要复制投影循环。[OpenTelemetryProjectionMetrics](../ddd4j-metrics/src/main/java/io/ddd4j/metrics/OpenTelemetryProjectionMetrics.java)                                                                                                                                                                                                      |
| [annotation](../ddd4j-annotation/AGENTS.md)、[kit](../ddd4j-kit/AGENTS.md)、[ddd-rules](../ddd4j-ddd-rules/AGENTS.md)   | annotation 表达可读取的元数据，kit 提供可复用操作；Clean、COLA 规则从外部检查应用分层                                           | 声明的语义、通用工具、架构约束分别在其所有者处维护。是否采用 Clean 或 COLA 由消费工程决定                                                                                                                                                                                                                                                                                                                  |
| [dependencies](../ddd4j-dependencies/AGENTS.md)、[bom](../ddd4j-bom/AGENTS.md)、[parent](../ddd4j-parent/AGENTS.md)     | Core 的直接 Maven parent 是 `ddd4j-dependencies`。`ddd4j-bom` 管理供外部导入的框架工件版本，`ddd4j-parent` 提供可继承的构建约定 | 版本和构建治理。导入 BOM 或继承 parent 不会自动创建仓储、发布器或事务管理器                                                                                                                                                                                                                                                                                                                                |
| [samples](../ddd4j-samples/AGENTS.md) 与外部业务脚手架                                                                  | 仓内示例展示业务如何组合能力。外部 `ddd4j-boot` 等脚手架面向完整应用选择依赖、默认配置和组装方式                                | 业务用例与特定应用的启用策略。仓内 runtime 负责所选容器的接线，完整应用的启动方案属于消费方                                                                                                                                                                                                                                                                                                                |

## 四、用一次真实支付读懂这些边界

Javalin CQRS 订单示例有两条可以分别调用的路径。支付请求更新交易表，重建请求才更新查询快照。两条路径共享订单标识和租户，发生时间可以不同。

```mermaid
flowchart LR
    Pay["支付请求"] --> Cmd["命令执行器"]
    Cmd --> Use["应用服务"]
    Use --> Agg["TradeOrder 校验并转换状态"]
    Agg -->|发生变化| DB["持久化并提交订单"]
    DB -->|提交返回后| Pub["发布领域事件"]
    Rebuild["显式重建请求"] --> Read["读取已提交订单"]
    DB -. 提供状态 .-> Read
    Read --> View["按租户和订单号保存快照"]
    Get["查询请求"] --> View
```

1. **入口与分派。** `JavalinCqrsApplication.startCatalog` 创建事件发布器，把 `CatalogCqrs.executor(api)` 交给 Javalin
   命令总线。支付路由提取租户、订单号、幂等键和请求体。HTTP 适配构造 `ConfirmTradePaymentCmd`，应用执行器将它交给
   `CatalogService`。这些动作把 HTTP
   输入翻译成领域用例。[JavalinCqrsApplication](../ddd4j-samples/ddd4j-sample-javalin-cqrs/src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java) · [CatalogCqrs](../ddd4j-samples/ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java) · [CatalogApi](../ddd4j-samples/ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java) · [CatalogCommands](../ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/executor/CatalogCommands.java)
2. **领域决定。** 应用服务在租户事务中通过 `TradeOrderRepository.lockByOrderNo` 读取订单。`TradeOrder.confirmPayment`
   校验状态及折扣后应付金额，首次成功返回已确认的新聚合，并登记 `TradeOrderPaymentConfirmed`
   。若已确认且金额相同，返回原对象。订单类型和支付规则都由示例领域模块定义，Core
   提供聚合及事件列表。[TradeOrderRepository](../ddd4j-samples/ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/gateway/TradeOrderRepository.java) · [TradeOrder](../ddd4j-samples/ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)
3. **事务与通知。** `CatalogService.change` 识别返回的对象是否仍是原实例，相同则跳过更新和事件。发生转换时，在事务内更新订单并取出事件。
   `CatalogDatabase.execute` 完成 MyBatis
   提交并返回后，应用服务才逐个调用发布器。因此提交失败不会走这段发布；发布失败时，已提交的订单不会随之回滚。如果产品要求“数据库写入成功的事件最终一定要尝试发送”，应设计同事务
   outbox
   和后续派发。[CatalogService](../ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java) · [CatalogDatabase](../ddd4j-samples/ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java)
4. **读侧独立。** 写端完成后，`CatalogCqrs.order` 从查询视图取快照。显式调用 `project`，`CatalogOrderView.rebuild`
   才按租户和订单号读取已提交交易并重建内存快照。这个例子以交易表为恢复来源，重启后要再次重建视图。若改用事件溯源，才会沿
   `EventStore.read → loadFromHistory`
   恢复聚合。[CatalogOrderView](../ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/projection/CatalogOrderView.java) · [CatalogTradeTest](../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java)

由此可以判断一个需求应交给谁： **变更支付金额规则，改订单聚合；变更事务内怎样锁订单，改 JDBC 仓储；变更请求头，改入口；变更所有聚合的历史回放语义，才改
Core。** 同一领域行为可进入不同框架，而数据库提交、事件送达和查询可见始终是三个可分别观察的结果。

## 五、修改共享实现时必须保住的语义

下面按“哪个消费方会观察到差异”列出约束，供实现和评审时使用。

### 写侧与持久化

- **所有命令入口观察同一分派结果。** 默认总线构造时快照执行器声明的类型，按运行时具体类路由。重复映射在构造时失败，父类执行器不会自动接收子类。可扩展的缺失发现只缓存成功结果。执行器得到原命令，返回的
  `R` 和抛出的异常原样传出。Spring 的正常返回（包括业务失败 `R`
  ）与运行时异常遵循其事务代理的不同规则。[DefaultCommandBusCompatibilityTest](src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java) · [SpringCommandTransactionTest](../ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/command/SpringCommandTransactionTest.java)
-
**把泛型解析和实例注册分开。** [AbstractAggregateRepository](src/main/java/io/ddd4j/core/ddd/repository/AbstractAggregateRepository.java)
以公共基类的 M、P、Q、ID 解析并缓存类型，显式构造器给出的 M 和 P 只作用于该实例。子类完成资源装配后调用
`registerToRegistry()`
。同步仓储继承 [AggregateCrudRepository](src/main/java/io/ddd4j/core/ddd/repository/AggregateCrudRepository.java) 的
`withRepository`，响应式仓储沿用订阅上下文。只在类型缓存里保存类，不保存连接或仓储实例。
- **一个模型对应多个具体查询时先指定默认查询。** 宿主在仓储初始化前调用
  `RepositoryRegistry.registerDefaultQuery(Order.class, OrderQuery.class)`。按模型找仓储和 PO 时选默认查询对应的实现，按其他具体
  Query
  反查时仍能选中各自的仓储。未指定时拒绝第二个不同的默认查询，见 [RepositoryRegistryTest](src/test/java/io/ddd4j/core/ddd/repository/RepositoryRegistryTest.java)。
- **普通仓储的能力按实际实现判断。** `Repository` 最小契约是 `findById` 和 `save`，若干批量、条件删除和分页默认抛出不支持异常。
  `aggregate.save()` 按聚合具体类查仓储，`query.page()` 按查询具体类查仓储。出现“能存不能查”时，先看是否同时注册了这两个键，再检查线程覆盖、全局
  SPI
  和静态映射三层。[Repository](src/main/java/io/ddd4j/core/ddd/repository/Repository.java) · [RepositoryRegistry](src/main/java/io/ddd4j/core/ddd/repository/RepositoryRegistry.java)
- **领域状态、事件登记和事件发布各有时点。** `registerEvent` 只登记；`apply` 校验路径首段为 `AggregateRootId`，优先查找
  `@EventHandler` 并在处理成功后登记。`loadFromHistory` 按顺序恢复状态，重放时可跳过标有 `ignoreOnReplay` 的处理器。
  `domainEvents()` 是只读视图，`pullDomainEvents()`
  取独立副本后立即清空。[事件应用决策](../docs/adr/0006-apply-reflection-mechanism.md) · [AggregateRootEventsTest](src/test/java/io/ddd4j/core/ddd/model/AggregateRootEventsTest.java) · [AggregateRootRoutingFailFastTest](src/test/java/io/ddd4j/core/ddd/model/AggregateRootRoutingFailFastTest.java)
- **ES 仓储按加载该聚合实例时的版本更新。** `add` 的期望版本为 0。对已跟踪实例，`update` 使用该对象上次加载或成功追加的版本。同
  ID 的历史版和最新版可以同时存在。仓储先复制待提交事件，`append` 正常返回后才清空并更新跟踪版本。未被该仓储跟踪的对象会回读当前流版本。若适配器参与外层事务，
  `append`
  返回和物理提交仍有先后。[DefaultEventSourcingRepository](src/main/java/io/ddd4j/core/ddd/repository/DefaultEventSourcingRepository.java) · [DefaultEventSourcingRepositoryMustTest](src/test/java/io/ddd4j/core/ddd/repository/DefaultEventSourcingRepositoryMustTest.java)
- **存储格式也属于跨模块契约。** 流版本用于单聚合的并发检查，`read(fromVersion,toVersion)` 区间两端均包含，
  `readAll(fromPosition,limit)` 的起点也包含。事件 ID、实体路径、关联 ID 与直接原因 ID 要经存储和回放保持。强类型 JSON
  读写使用传入 mapper 的副本；按类名读回的入口另有类型过滤和 Map
  回退规则。[EventStoreContractTest](src/test/java/io/ddd4j/core/cqrs/eventstore/EventStoreContractTest.java) · [EventPayloadSerializer](src/main/java/io/ddd4j/core/cqrs/eventstore/jackson/EventPayloadSerializer.java) · [EventDeserializer](src/main/java/io/ddd4j/core/cqrs/eventstore/EventDeserializer.java) · [ReplayCausalityPreservedMustTest](src/test/java/io/ddd4j/core/cqrs/eventstore/ReplayCausalityPreservedMustTest.java)

### 读侧、竞争与生命周期

- **以 reader 的下一位置推进。** 例如从 10 开始，reader 返回 `EventChunk.empty(14)`，说明扫描已越过不匹配的事件。本轮不用调用视图处理器，检查点仍可推进到
  14。普通路径在视图成功后更新位置，两步之间出错可能导致同一批再次处理。在需要原子提交的路径，committer
  必须将视图工作与条件更新放入同一事务。旧位置已被替代则返回 `SUPERSEDED`
  并跳过工作，工作开始后才发现竞争则要整笔回滚。[ProjectionRunnerBehaviorTest](src/test/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunnerBehaviorTest.java) · [ProjectionCommitter](src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionCommitter.java) · [JpaProjectionCommitterPostgresIT](../ddd4j-data/ddd4j-data-event-store-jpa/src/test/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitterPostgresIT.java)
- **并发和调度有不同的所有者。** `runOnce` 的互斥范围是同一 runner 内的 `streamId`。`runAll` 遇错向上传播，`runAllIsolated`
  按视图累计连续失败，每 5 次通知一次，成功后清零。该通知不自动暂停调度。`DefaultViewManager`
  持有调度句柄，启动中途失败会撤销已取得的句柄；取消失败的句柄保留，重启前需要处理。[ProjectionRunner](src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java) · [DefaultViewManager](src/main/java/io/ddd4j/core/cqrs/readmodel/DefaultViewManager.java) · [ProjectionCircuitIsolationContractTest](src/test/java/io/ddd4j/core/cqrs/readmodel/ProjectionCircuitIsolationContractTest.java)
- **选择与调用方相符的分派器。** `DefaultQueryBus.ask` 对一个查询选择一个处理器。`ProjectionDispatcher.runByEvent`
  对匹配事件类型的多个投影处理器分别执行并汇总失败。`TypedEventDispatcher`
  以事件类型名查找，再校验载荷类型。这三个入口对应“取得一个答案”“更新订阅该事件的视图”“按记录中的类型分派”三种调用意图。[DefaultQueryBus](src/main/java/io/ddd4j/core/cqrs/query/DefaultQueryBus.java) · [ProjectionDispatcher](src/main/java/io/ddd4j/core/cqrs/readmodel/handler/ProjectionDispatcher.java) · [TypedEventDispatcher](src/main/java/io/ddd4j/core/cqrs/readmodel/TypedEventDispatcher.java)

### 作用域、用例协调和对外结果

| 边界             | 维护判断                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
|------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| SPI 和线程复用   | `Contexts` 按线程、全局两个层次查找匹配类型。`ThreadContext.open(snapshot)` 在当前线程安装映射副本，按嵌套顺序关闭时恢复原值。`SpiRegistrationScope` 启动失败时撤销已装项，关闭时按实例身份恢复前值，并清理调用线程上下文。另一个运行时已接管同一键时，应保留新持有者。[ThreadContext](src/main/java/io/ddd4j/core/context/ThreadContext.java) · [SpiRegistrationScopeTest](src/test/java/io/ddd4j/core/context/SpiRegistrationScopeTest.java)                   |
| 身份、语言、追踪 | `SubjectKit.getSubject()` 优先使用直接绑定的主体，指定 realm 的重载向 provider 查询。显式 Locale 查询结束后恢复旧语言。启用 `TraceContextBridge` 时，关闭作用域分别恢复线程中的 trace ID 和 MDC。排查跨请求污染，要观察请求退出后线程原本应有的值。[SubjectKit](src/main/java/io/ddd4j/core/util/SubjectKit.java) · [I18nKit](src/main/java/io/ddd4j/core/util/I18nKit.java) · [TraceContextBridge](src/main/java/io/ddd4j/core/context/TraceContextBridge.java) |
| 应用内协调       | `UnitOfWork.execute` 将正常返回视作提交并运行回调，真实数据库事务由外层建立。`Saga` 顺序执行步骤，遇前向运行时异常时逆序补偿此前成功的步骤，一个实例只执行一次。补偿名单记录已尝试的动作，远端副作用仍以实际端口结果为准。[UnitOfWork](src/main/java/io/ddd4j/core/cqrs/uow/UnitOfWork.java) · [Saga](src/main/java/io/ddd4j/core/cqrs/saga/Saga.java)                                                                                                           |
| 调用者可见的响应 | `R.isOk()` 接受 `OK(0)` 和 `SUCCESS(200)`，`isSuccess()` 只接受后者。`fail(String)` 把参数用作消息，`fail(Serializable)` 把它用作错误码。改签名时检查调用表达式的声明类型、返回值与序列化字段，再到 Web 模块查 HTTP 映射。[R](src/main/java/io/ddd4j/core/api/R.java) · [RTest](src/test/java/io/ddd4j/core/api/RTest.java) · [ExceptionCodeOverloadContractTest](src/test/java/io/ddd4j/core/exception/ExceptionCodeOverloadContractTest.java)                  |
| 支撑能力         | `Cache` 的可选原子操作要看后端实现。`ReadinessReport` 汇总已注册贡献者，空集合可报告 ready。因此服务启动但没有预期探针时，首先检查运行时注册。`ProfileManager` 和 `BaseCoreProperties` 提供基础值，属性绑定留给消费方。[AtomicCache](src/main/java/io/ddd4j/core/cache/AtomicCache.java) · [ReadinessReport](src/main/java/io/ddd4j/core/health/ReadinessReport.java) · [ProfileManager](src/main/java/io/ddd4j/core/ProfileManager.java)                        |

### 内存主体与请求作用域

`subject.memory` 提供默认的进程内主体。各实例共享令牌、登录标识和账号禁用索引，登录、刷新和退出在同一个锁下维护会话索引。后台当前令牌由普通
`ThreadLocal` 保存。Web 层使用 `forToken` 创建当前令牌独立的请求视图，仍能验证由同一进程签发的令牌。没有已绑定主体的 Web
请求通过 provider 获得匿名视图，Web
请求结束后由宿主恢复上下文。[内存主体](src/main/java/io/ddd4j/core/subject/memory/InMemorySubject.java) · [主体提供器](src/main/java/io/ddd4j/core/subject/memory/InMemorySubjectProvider.java) · [认证事件契约](src/test/java/io/ddd4j/core/subject/memory/InMemorySubjectAuthEventContractTest.java)

## 六、用哪一层证据判断改动正确

| 要证明的事                                         | 对照入口                                                                                                                                                                                                                                                                                                                                                                                            |
|----------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 领域规则、持久化、发布和投影在同一用例中各发生几次 | [CatalogTradeTest](../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java) 覆盖四表订单路径；先确认观察的是写模型、已发布事件，还是显式重建后的快照                                                                                                                                                                                                    |
| Core 算法在所有消费方应遵守什么                    | [DefaultCommandBusCompatibilityTest](src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java)、[EventStoreContractTest](src/test/java/io/ddd4j/core/cqrs/eventstore/EventStoreContractTest.java)、[ProjectionRunnerFailureContractTest](src/test/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunnerFailureContractTest.java) 分别覆盖命令、存储、投影失败契约              |
| 某个实现能兑现框架或数据库的保证                   | [SpringCommandTransactionTest](../ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/command/SpringCommandTransactionTest.java) 检查代理事务；[JpaProjectionCommitterPostgresIT](../ddd4j-data/ddd4j-data-event-store-jpa/src/test/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitterPostgresIT.java) 检查真实 PostgreSQL 的回滚与竞争。这一层提供 Core 内存实现无法给出的证据 |
| 拟加的依赖是否改变了分层                           | [CoreIndependenceTest](src/test/java/io/ddd4j/core/arch/CoreIndependenceTest.java)、[CqrsModuleIndependenceTest](src/test/java/io/ddd4j/core/cqrs/command/arch/CqrsModuleIndependenceTest.java)，并检查 [本模块 POM](pom.xml) 的直接依赖、可选作用域和继承来源                                                                                                                                      |

本指南适用于 `2.0.x` 的 JDK 17 源码。维护者需要进行定向回归时，从仓库根目录选择对应模块和用例。例如修改聚合的版本跟踪，可使用下列命令。第一条定位该契约，第二条覆盖
Core 模块生命周期。

```sh
./mvnw -pl ddd4j-core -am -Dtest=DefaultEventSourcingRepositoryMustTest,EventStoreContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-core -am verify
```
