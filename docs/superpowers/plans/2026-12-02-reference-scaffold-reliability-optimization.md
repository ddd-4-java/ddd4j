# DDD4J 参考脚手架融合与可靠性完善实施计划

- 状态：核心完成定义与主要容器扩展验收已通过，生产边界见保留项（2026-12-03）
- 日期：2026-12-02
- 目标仓库：`/Users/wandl/workspaces/workspace-ddd4j/workspace-ddd4j-boot/ddd4j`
- 参考仓库：`/Users/wandl/workspaces/workspace-bmgw/codeup/ddd4j`
- 规格体系：沿用本仓库 Superpowers specs/plans 与 ADR，不初始化另一套流程

## Context

当前 `io.ddd4j:ddd4j:2.0.x` 是在参考仓库的早期 Spring 脚手架基础上，扩展出的多容器 DDD/CQRS/ES
基础库。目标不是回到参考版，也不是只完成可靠性改造，而是：

1. 保留当前版已经形成的 DDD、CQRS、ES、多容器与契约测试优势；
2. 选择性补回早期脚手架的查询、CRUD、业务键、聚合填充、延迟事件和自动装配体验；
3. 补齐当前版尚未闭环的 Outbox/Inbox、集成事件契约、投影事务与跨实例一致性；
4. 用兼容性测试、真实数据库/Broker 故障测试和 DDD 架构规则约束迁移。

实施后形成两条清晰路径：

- **标准 DDD 路径**：Application Service 显式编排业务用例、事务、领域事件转换及端口调用。
- **兼容脚手架路径**：保留旧 CRUD、动态查询和 Active Record 入口，但收敛其字段、租户、批量和失败语义，不将其冒充为标准 DDD
  或可靠消息实现。

### 证据边界

- 两个仓库都存在 `.codegraph/codegraph.db`。调研阶段优先使用 `/Users/wandl/.local/bin/codegraph`，但计划模式的命令守卫拦截了参考仓库的
  `status/query/explore` 等 CLI 调用，未实际取得参考图谱结果，也未执行 `init/index/sync`。最终判断以当前 POM、源码、ADR
  和定向检索为准。
- 当前版索引有待同步变更，且发现过旧继承关系；实施继续以当前源码为准，不盲目信任索引。
- 参考仓库全仓未找到 `src/test`、CI 或 Testcontainers 资产；`base-parent/base-security` 与 `ddd-demo` 不属于根
  Reactor，不能视为已验证模块。参考 Demo 还存在 `ErpListener` 调用不存在的 `DomainEvent.async` 的源码问题。
- 本计划制定阶段未执行 Maven、应用或 Testcontainers。文中的测试是实施验收要求，不是当前通过结论。

## 一、比较结论：补什么、保留什么、优化什么

### 1. 当前版必须保持的核心资产

| 资产                  | 当前实现与约束                                                                                                                                     |
|-----------------------|----------------------------------------------------------------------------------------------------------------------------------------------------|
| 精确命令路由          | 保留 `DefaultCommandBus` 的精确运行时类型路由、重复注册失败和未注册失败；遵守 ADR-0004，不引入另一套路由。                                         |
| 聚合与事件回放        | 保留 `AggregateRoot.apply` 与 `loadFromHistory` 的区别、事件元数据及 `@EventHandler`；不能把参考版 Spring `ApplicationEvent` 回灌到 core。         |
| EventStore 与乐观并发 | 保留四方法 SPI、`version/position/expectedVersion`、整批冲突及聚合实例级版本跟踪；遵守 ADR-0005。                                                  |
| 多容器与契约测试      | 复用 `runtime-testkit`、`web-testkit`、EventStore 各后端契约和现有 Testcontainers，不为每个框架复制核心算法。                                      |
| 投影公共算法          | 保留 `ProjectionRunner` 的读取、处理、失败不推进及空过滤结果按源 `nextEventNumber` 推进。                                                          |
| MQ 核心协调器         | 复用 `MQOutboxDispatcher`、`MQInboxProcessor`、租约/重试/死信、Kafka 多分区失败恢复及 RabbitMQ 生命周期；不回退到参考版吞异常、无 ACK 确认的实现。 |
| 小仓储核心            | 保留 `Repository` 的 `findById/save` 最小承诺与业务端口扩展，不恢复参考版巨型 `BaseRepository`。                                                   |
| DDD 分层规则          | 保留 Clean/COLA ArchUnit 与 domain 不依赖框架的限制；标准样例继续使用 `order-domain/application/adapter/jdbc/start/testkit`。                      |

### 2. 参考版可以补回的能力，但必须换实现或明确边界

| 能力                                          | 当前差距                                                                                                            | 推荐补充方式                                                                                                                                           |
|-----------------------------------------------|---------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| 动态查询后缀                                  | 当前 `AggregateControllerSupport.query` 只做 Map→Query Bean 绑定，而 ORM 主要读取 Lambda 条件；旧字段不必然进入 SQL | 新增受控 `LegacyQueryBinder`，把旧后缀转换为 `PropertyRef`/Lambda 条件；字段、操作符、排序、JSON 路径全部白名单化，禁止任意 `having/groupBy` 透传。    |
| 通用 CRUD 写入语义                            | 当前 `AggregateController` 的 update/saveBatch/updateBatch 都逐项调用 `save`                                        | 恢复原端点的语义而非 Active Record：update→`updateById`，save→`insertOrUpdate`，批量→`saveBatch/updateBatchById`；事务由应用服务/事务端口明确控制。    |
| 唯一查询与第一条                              | 当前 `Query.one()/first()` 都退化为 `findFirst`                                                                     | 保持旧 `one/first` 兼容，新增 `findExactlyOne`/`oneExact`；非 0/1 行明确失败，不能静默把多行查询当成唯一结果。                                         |
| 业务键访问                                    | 当前 MyBatis-Plus 已有单键查询、更新和批量查询，缺批量更新及按业务键删除；core 没有统一业务键端口                   | 仅在有真实兼容调用方时，在具体业务仓储/MyBatis 适配器补齐；不扩大 core，不恢复聚合主动定位仓储。                                                       |
| 聚合填充                                      | 当前已有 `Query.fills`、`AggregateQueryResultFiller` 和桥接测试，但默认 `Repository.fill` 是空实现                  | 保留读侧扩展点，补实际业务填充、批量去重、租户隔离、N+1 限制与异常测试；不能误称为事件投影。                                                           |
| 延迟事件                                      | 当前 core 无对应 API，Spring 专属 `SpringDomainEvent` 已保留内存定时能力                                            | 不扩大 core 事件职责。本地定时通知维持 best-effort；跨进程延迟集成事件使用 `MQOutboxRecord.availableAt`，获得持久化恢复。                              |
| Boot 自动装配                                 | 当前刻意把深度 Boot 装配留在外部 Boot 仓库                                                                          | 在外部 Boot 仓库实现条件装配与配置元数据；使用 Boot 当前支持的 `AutoConfiguration.imports`，不将 Boot 依赖塞回 core。                                  |
| MySQL upsert/JSON 查询、监控、认证、WebSocket | 当前已有更强 ORM/监控/Auth 基础，旧安全栈和裸线程模型过时                                                           | 仅按真实需求做独立可选适配：MySQL 方言、日志脱敏、Spring Authorization Server/OIDC、受管连接生命周期；不得原样复制旧 OAuth2/javax/静态 SpringContext。 |

### 3. 明确不移植的参考设计

- `Model.save/update`、`BaseRepository.of→SpringContext.getBean` 作为新业务主路径。
- core `DomainEvent extends ApplicationEvent`、事件对象自行调度或访问静态容器。
- Command DTO 直接查库、保存并发布 Spring 事件。
- 任意模型 CRUD 绕过应用服务和聚合不变量。
- 无约束的 `having/groupBy/orderBys/JSON_CONTAINS`、字符串替换 SQL、动态模型名全局覆盖。
- 缺租户即放行的过滤策略、直接信任客户端租户头、认证失败时输出 Token。
- Kafka/Rabbit 无发布确认、RocketMQ 异常仍成功、MQ 初始化或持久化失败仅记录后继续。
- 已废弃 `AuthorizationServerConfigurerAdapter`、`WebSecurityConfigurerAdapter`、`javax.servlet`、旧 Spring OAuth2。
- 参考仓库嵌套 Demo/Security 的“可编译、可运行”假设；必须独立验证后才能作为行为参考。

## 二、目标架构与一致性契约

```mermaid
flowchart TB
    Legacy["兼容 CRUD / LegacyQueryBinder"] --> Guard["模型、字段、租户与操作白名单"]
    Guard --> App["Application Service<br/>用例与事务边界"]
    Http["业务 HTTP / MQ Adapter"] --> App
    App --> Domain["Aggregate / Domain Service<br/>业务不变量 + DomainEvent"]
    App --> Repo["业务 Repository Port"]
    App --> Mapper["DomainEvent → IntegrationEvent"]
    Repo --> Store["JPA / EventStore / ESDB"]
    Mapper --> Outbox["MQOutboxStore<br/>与业务写入同事务"]
    Outbox --> Dispatcher["MQOutboxDispatcher"]
    Dispatcher --> Broker["Kafka / RabbitMQ"]
    Store --> Relay["ESDB / R2DBC Relay"]
    Relay --> Broker
    Broker --> Inbox["MQInboxStore + 消费事务"]
    Inbox --> App
    Store --> Projection["ProjectionRunner"]
    Projection --> Committer["ProjectionCommitter<br/>条件位置 + 视图事务"]
```

### 核心约束

1. **DomainEvent 与 IntegrationEvent 分离**：DomainEvent 保留聚合路径、版本、因果、回放和本地处理；IntegrationEvent 使用稳定
   `eventType + schemaVersion`，包含 `eventId/aggregate/tenant/occurredAt/correlationId/causationId/payload`，不依赖 Java
   简单类名作为公开协议。映射由 Application Service 完成；Envelope 可放在 `ddd4j-mq-core`，不是领域层继承 MQEvent。
2. **不承诺全局恰好一次**：关系型业务与 Outbox 原子提交；Broker 至少一次；Inbox 和业务写入同事务；外部副作用使用其自身幂等键。
3. **EventStoreDB 使用可恢复 Relay**：追加成功→按全局 position 读取→转换并等待 Broker ACK→保存 checkpoint；不引入 XA。
4. **R2DBC 保持端到端响应式**：不在 event loop 复用带 `block()` 的同步 EventStore/Projection 适配器；另设响应式提交和
   Relay 端口。
5. **兼容 API 不静默变义**：`one/first`、SpringCommandBus 事务结果、旧 Active Record、SpringDomainEvent 和直接 MQ 发布在
   `2.0.x` 保留；新可靠性语义通过新端口、明确装配模式或 opt-in 提供。
6. **多实例不靠单机锁冒充协调**：数据库租约/CAS/条件位置更新是权威；Redisson 锁或 Quartz 只可作为辅助，不作为唯一正确性依据。

## 三、实施阶段与具体文件

### 阶段 0：基线、规格与保护网

1. 保存本计划和 ADR `docs/adr/0007-integration-event-delivery-and-projection-commit.md`。
2. 补充 A/B 能力矩阵，标明“保持、兼容、补回、重构、不移植”；参考版嵌套模块单列“未验证”。
3. 执行当前基线：
    - `DefaultCommandBusCompatibilityTest`、`DefaultEventSourcingRepositoryMustTest`、`EventStoreContractTest`、
      `ProjectionRunnerBehaviorTest`、`SpringCommandTransactionTest`；
    - `MQOutboxDispatcherTest`、`MQInboxProcessorTest`、Kafka/RabbitMQ 定向测试、`QuarkusDurableProjectionIT`；
    - `AggregateQueryResultFillerTest`。
4. 新增 Legacy Web 兼容性测试：
    - `ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/api/AggregateControllerContractTest.java`
    - `ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/api/LegacyQueryBinderTest.java`
      覆盖旧后缀是否真实进入 SQL、update 不得隐式插入、批量是否使用批量端口、整批事务、唯一查询、租户与非法字段拒绝。
5. 冻结 `DomainEvent` JSON、CommandBus、Spring 失败 R 提交、EventStore 并发及投影检查点的现有测试，不能以“架构更标准”为由改验收迁就新实现。

### 阶段 1：DDD 标准路径与版本化集成事件

1. 在 `ddd4j-mq-core/.../integration/` 新增 `IntegrationEventEnvelope`、`IntegrationEventMapper`、`PublishResult`（
   `PUBLISHED / NO_ROUTE / STORED_FOR_RETRY / UNKNOWN`）、`ReliableEventWriter` 与 best-effort 兼容适配。
2. 保留 `DomainEventPublisher` 与 `MqDomainEventPublisher` 旧路径，但不再把 `MQEvent.publish` 的无路由 warn-and-return
   视为可靠投递成功。
3. 以 `CatalogService` 为参考应用服务模式，新增独立可靠下单样例，不改变现有简单 CQRS 样例：
    - Application Service 显式使用事务端口；
    - 聚合只产生 DomainEvent；
    - Application Service 在保存前复制待转换的领域事件；
    - 同事务保存业务状态/领域事件与 Outbox；
    - 事务失败丢弃聚合实例，重试重新加载，避免 `DefaultEventSourcingRepository.append` 后清空事件导致旧实例误重放。
4. 增加 DDD 规则：新业务 `domain` 禁止调用 `RepositoryRegistry`、`Contexts`、MQ/Web/ORM 和 IntegrationEvent 发布；旧兼容 API
   不删除，但不作为新样例推荐。
5. 修正 `core/cqrs/query/View.java` 与 `ProjectionView` 的文档/继承偏差，先加契约测试再决定最小兼容修复，避免新投影代码误用。

### 阶段 2：生产级 JPA Outbox/Inbox 与 Spring 纵向链路

1. `ddd4j-data-mq-store-jpa` 提供 `JpaMQOutboxStore`、`JpaMQInboxStore`、`OutboxRecordEntity`、`InboxRecordEntity`
   与映射器；Spring 的业务写入入口为 `SpringIntegrationEventWriter`。
2. 复用 `JpaEventStore.participating/participatingManaged` 加入调用方事务；事务中禁止调用 Broker。
3. 复用 `MQOutboxDispatcher` 和 `MQInboxProcessor`，实现：
    - 数据库原子 claim、`leaseOwner + leaseUntil`；
    - 到期租约接管、旧 owner 不得覆盖新 owner；
    - 使用 attempts/version 条件确认，防止旧实例完成提交；
    - 发送并等待原生 ACK 后才 `markPublished`；
    - 失败退避、DEAD、显式 replay；
    - Inbox `consumerId + messageId` 唯一约束，业务写入与 marker 同事务。
4. 表结构使用标准 DDL 与完整字段注释：Outbox 投递索引、Inbox 唯一约束、必要审计字段；不使用动态条件 DDL，不盲目增加业务表字段。
5. 在 `ddd4j-runtime-spring` 只做事务/调度/生命周期接线，将 dispatcher 纳入 readiness 与现有 MQ 资源关闭；外部 Boot
   仓库后续负责条件装配。
6. Kafka/RabbitMQ 增加明确异常分类：可重试技术异常、不可重试业务异常、poison-message 的 DLQ/ACK-drop 策略、ACK
   超时后的结果未知。新可靠入口必须显式返回或抛出可判断结果，旧 warn 路径保持兼容但标明 best-effort。

2.0.x 后续接入原生 JDBC，在 Data 下与 JPA、R2DBC 并列发布三个消息存储工件。JDBC 以相同的消息表和 MQ Core
契约验收业务回滚、独立领取、租约接管、退避、死信重放及并发 Inbox
去重。工件与包名迁移见 [接入说明](../../../REFACTOR_MIGRATION.md#mq-store-2x)。

### 阶段 3：投影条件提交与跨实例正确性

1. 在 core 增加窄端口 `ProjectionCommitter` 和结果 `COMMITTED / SUPERSEDED / FAILED`：
   `commit(streamId, expectedPosition, nextPosition, viewWork)`。
   保留 `ProjectionRunner` 公共算法、指标与本地重入保护；兼容默认路径仍可使用原 `ProjectionService`，durable 模式必须走条件提交。
2. 复用 Quarkus 的 `QuarkusProjectionRunner` 和 `QuarkusDurableProjectionIT` 作为事务参考，不直接复制到其他容器，也不宣称
   JTA 注解本身解决了多实例竞争。
3. JPA Committer 协议：读取/锁定检查点；校验仍为 `expectedPosition`；已被其他实例推进则返回 SUPERSEDED，不执行
   viewWork；否则在同一事务更新视图与 `nextPosition`；首次位置初始化、空过滤结果推进、视图或检查点失败均纳入测试。
4. Spring 使用真实事务代理或 `TransactionTemplate`，避免自调用导致 `@Transactional` 失效；其他 runtime 必须声明
   durable、best-effort 或拒绝配置，不静默降级。
5. Redis/Elasticsearch/外部 HTTP 视图使用 `viewName + eventId` 幂等记录或目标唯一键，明确至少一次重放，不能承诺与关系型检查点原子提交。
6. 跨实例协调采用数据库条件位置/租约，不单独依赖 `runningStreams`、Redisson `tryLock` 或 Quartz 回调。

### 阶段 4：兼容脚手架补回与收紧

1. `LegacyQueryBinder` 置于 Web/ORM 适配边界，支持确有调用方的 `Start/End/In/NotIn/Like/Not/Min/Max/ors/keyword`，转成现有
   `PropertyRef`、LambdaCondition 与 `withPO` 受控作用域；模型、字段、操作符、排序、关联填充白名单；`having/groupBy` 不直接透传；
   `InJson` 独立 MySQL 方言适配，路径和值绑定。
2. 修改 `AggregateController`：`updateById`、`insertOrUpdate`、`saveBatch`、`updateBatchById`
   ；批量通过应用服务/事务端口明确“整批原子”或“逐项独立”；通用动态端点只允许显式注册的 CRUD/管理模型；领域用例仍走
   Application Service。保留旧 `CRUDController` 的 deprecated 定位。
3. `one/first` 保持兼容，新增 `findExactlyOne`；`getByKey/listByKey/updateByKey` 继续复用 MyBatis-Plus
   实现；确有调用方再补批量更新/deleteByKey，禁止为功能齐全扩大 core。所有 ID/业务键读取、修改、删除都核对租户与授权条件。
4. 在 `AggregateQueryResultFiller` 与 `Query.doFills` 基础上补实际聚合填充实现；使用批量查询与去重，限制递归深度和
   N+1；不吞掉缺仓储/填充失败；保留读侧组装语义。
5. `SpringDomainEvent` 继续承载进程内 best-effort 定时事件，文档明确重启不保证；跨进程延迟仅通过 Outbox `availableAt`。

### 阶段 5：ESDB、R2DBC 与外部 Boot 装配

1. ESDB Relay：复用全局 position 与 IntegrationEvent 映射；Broker ACK 成功后保存 checkpoint，失败可恢复，重复由
   messageId/Inbox 去重；无匹配集成事件时也按源 position 推进。
2. R2DBC：新增响应式 Outbox/Inbox、ProjectionCommitter 与 Relay；保持 Mono/Flux 的开启、提交、回滚、连接关闭在同一链中；禁止用同步适配器的
   `block()` 冒充响应式；Kafka 可提供独立异步确认适配，不能同时宣称 `Future.get()` 是非阻塞。
3. 外部 Boot 仓库先核实真实路径、Git 分支、AGENTS 与规格：使用当前 Boot 支持的 `AutoConfiguration.imports`；按
   classpath/property/missing bean 条件装配；支持用户覆盖、配置校验、启动失败与关闭清理；使用 `ApplicationContextRunner`
   测试。该仓库是独立变更，不与本仓库混提交。

### 阶段 6：按产品需求选择，不纳入默认核心

- MySQL scoped upsert/insert-ignore：`AutoCloseable` 作用域、`try/finally`、方言限制、唯一键与并发测试；不使用全文
  `.replace("INSERT", ...)`。
- Logback 告警：独立可选模块，复用现有渠道；限流、异步背压、脱敏，不记录 payload/Token。
- 认证服务/手机号/第三方登录：用 Spring Authorization Server/OIDC 与现代 Servlet API 新做 sample，不复制旧 OAuth2。
- WebSocket 客户端：受管 scheduler、心跳、重连和取消语义，不复制裸线程与静态 Map。
- Redis Pub/Sub：仅在确有兼容需求时提供，并明确无持久化/消费组/至少一次保证；不为了模块数量补功能。

## 四、迁移与发布策略

1. **2.0.x 兼容期**：新增端口和 opt-in 装配；旧 API 保持行为，样例分为简单 CQRS、可靠 Outbox、ESDB/Relay 三类。
2. **灰度顺序**：Spring+JPA → MySQL/PostgreSQL → Kafka/RabbitMQ → Quarkus durable 对齐 → ESDB → R2DBC → 其他 runtime。
3. **每个适配器单独声明能力**：`core-supported / compatible / experimental`，不能把 SPI 存在等同于生产保证。
4. **不跨仓库混提交、不擅自同步 1.0.x/3.0.x、不创建 worktree、不切换分支或部署**。需要发布时另行按实际授权执行。
5. 后续主版本若移除 CommandBus 事务或 Active Record，另做 ADR、调用方清单和迁移测试；本次不顺带改变“失败 R 也提交”的现有契约。

## 五、验证与完成门禁

### 1. 单元/契约测试

- LegacyQueryBinder：旧后缀→真实 Lambda/SQL 条件、字段/操作符/排序白名单、非法 JSON 路径、恶意 SQL 输入拒绝。
- CRUD：update-only、upsert、批量端口、整批事务、非空集合、重复模型名处理。
- `findExactlyOne`：0/1/多行结果；旧 `one/first` 行为不变。
- 填充：实际批量组装、租户隔离、N+1 上限、失败可见性。
- DomainEvent 旧 JSON 与回放兼容；IntegrationEvent 版本化 envelope 与因果/租户元数据 round-trip。
- DDD ArchUnit：新业务 domain 无静态容器、MQ、Web、ORM 依赖。
- ProjectionRunner 原有过滤、失败、空块位置推进测试不回归。

### 2. 真实数据库故障测试

- 业务与 Outbox 同时提交；Outbox 失败则业务与 EventStore 一起回滚。
- 两实例并发 claim 只有一个成功；旧 owner 不得确认或重排新 owner 的记录。
- 租约到期接管、发送成功确认前崩溃、retry/dead/replay。
- Inbox 同消息并发只有一次业务效果；不同 consumerId 隔离；失败业务与 marker 一起回滚。
- 投影视图失败、检查点失败、首次初始化、空过滤块推进。
- 两 runner 竞争同一 expectedPosition，只有一个执行关系型 viewWork，另一个 SUPERSEDED。
- 重启后续读、EventStore 并发冲突与旧聚合副本拒绝。

### 3. 真实 Broker 测试

- Kafka/RabbitMQ 连接中断、ACK 超时、不可路由、重复投递、poison message。
- Kafka 多分区失败不越过失败 offset，其他分区已拉取记录不丢。
- RabbitMQ required/optional listener 启动回滚/降级与资源所有权。
- 测试不止 MockConsumer；使用现有 Testcontainers/原生集成方式，Docker 不可用时明确标记未验证，不以编译或 Mock 代替。

### 4. 响应式与 ESDB

- R2DBC/WebFlux 全链无阻塞桥接；保留 Mono/Flux 的取消与连接清理。
- ESDB Relay 崩溃恢复，从 checkpoint 续读；允许重复，不允许无界跳过。
- 旧 DomainEvent 重命名不改变 IntegrationEvent 的公开 eventType/schema。

### 5. Boot 与应用验收

- `ApplicationContextRunner`：classpath/property 条件、用户覆盖、缺 Bean、启动失败、关闭清理。
- 可靠 Order 端到端：下单→数据库与 Outbox commit→Broker→Inbox→投影；验证重复与失败路径，不只 HTTP 200。
- 运行对应 Maven 模块的 `verify`、项目 Java 风格/架构/BOM 检查与 API 兼容门禁；查看 Surefire/Failsafe 报告确认测试实际执行。
- CI 按单元/契约/真实容器分层，报告未运行、跳过、环境失败与行为失败；不得以旧报告证明新实现。

## 六、完成定义

只有同时满足以下条件，才可将本计划标记完成：

1. Spring+JPA 的可靠 Order 纵向链路及真实数据库/Broker 故障测试通过；
2. 生产 JPA Outbox/Inbox 不再是仅有 SPI 和测试 fake；
3. IntegrationEvent 与 DomainEvent 公开契约分离，旧 DomainEvent 回放未破坏；
4. durable 投影在关系型视图与检查点上满足条件原子提交，并通过双实例竞争测试；
5. 动态 Web 的旧查询后缀真正进入受控查询，CRUD 批量和更新语义有回归测试，租户与字段白名单生效；
6. Quarkus 现有 durable 行为保持，其他 runtime 的支持等级明确；
7. ESDB/R2DBC 若未完成，则明确列为后续阶段，不提前宣称全后端可靠；
8. 参考版 Active Record、Spring 静态上下文、旧 OAuth2、吞异常 MQ、无约束 SQL 未回灌；
9. 规格、ADR、测试报告、支持矩阵和剩余风险一致更新，未验证项明确保留。

## 实施状态记录

- [x] 计划与 ADR 创建。
- [x] 现有基线测试完成并记录：核心 49+8、Spring/MQ 16、Quarkus durable 与聚合填充 4，均通过。
- [x] Legacy Web 失败契约建立，最小实现后 8 个定向测试全部通过。
- [x] IntegrationEvent 与可靠写入边界实现。
- [x] JPA Outbox/Inbox 与 Spring 纵向链路实现。
- [x] 投影条件提交实现。
- [x] Legacy 查询、CRUD、业务键和填充优化实现。
- [x] ESDB、R2DBC 与外部 Boot 条件装配实现。
- [x] 受影响回归、架构门禁与剩余风险报告完成。

### 最终验证证据（2026-12-03，JDK 17）

- 主仓库 12 个受影响模块分别执行完整 `verify`，共报告 **576 个测试，0 失败、0 错误**：MQ Core 93、JPA Delivery 8、R2DBC
  Delivery 14、ESDB 23、R2DBC EventStore 36、JPA EventStore 71、Spring Runtime 98、MyBatis-Plus 76、WebMVC 99、Clean DDD Rules
  13、Order Application 8、Panache 37。报告数来自各模块最终 Surefire 汇总，不以编译成功替代测试。
- 真实数据库/服务证据：可靠 Order MySQL + Kafka/RabbitMQ 端到端 6、ESDB EventStore 4 + Relay 2、JPA PostgreSQL 8 + MySQL
  3、JPA Delivery PostgreSQL 3、JPA ProjectionCommitter PostgreSQL 4、R2DBC PostgreSQL 4 + Delivery 4 + Projection 4 +
  Kafka Relay 1、Panache PostgreSQL 1、Quarkus durable 2、MyBatis-Plus MySQL 15，均实际执行且通过。
- 可靠 Order 的 6 个端到端用例覆盖：订单与 Outbox 原子提交、Outbox 表故障时订单回滚、真实 Kafka ACK、Kafka 连接失败退避后恢复、真实
  offset 重投下 Inbox 去重、消费失败时 Inbox/投影/检查点整体回滚后重试成功；RabbitMQ 另外覆盖 publisher confirm、真实
  requeue 去重和不可路由退避恢复。
- PostgreSQL 新组件验收覆盖：两个 worker 只有一个能认领、过期租约接管与旧 owner 拒绝、并发 Inbox 唯一键仲裁、投影视图/检查点失败回滚，以及
  R2DBC EventStore 到真实 Kafka callback ACK 后再推进 PostgreSQL checkpoint。
- Kafka 定向 4 个测试通过，其中真实 Kafka 容器 1 个；RabbitMQ 定向 11 个测试通过，其中真实 RabbitMQ 容器 9
  个。它们验证现有客户端与确认/生命周期能力， **不是新 Outbox/Relay 到真实 Broker 的端到端组合验证**。
- 外部 Boot 仓库两个目标模块完整 `verify` 通过：Core 18、MQ Core 11，共 29 个 `ApplicationContextRunner`/回归测试；
  `AutoConfiguration.imports`、classpath/property/missing bean、用户覆盖和启动失败均有覆盖。
- `verify-architecture.sh` 通过（MQ Core 93 + Clean 13 + COLA 7）；`check-bom-alignment.sh` 通过（69 个公开 Jar 坐标）；主仓库与
  Boot 的 `check_no_records.py` 均通过。
- 全仓 `verify-java-style.sh` 仍失败，输出包含大量本变更之外的既有 null 比较、直接日志工厂和控制台输出问题。本次修改的 Java
  文件已按相同规则定向复查，未再命中这些模式；不宣称全仓风格门禁通过。

### 当前支持矩阵

| 能力                                            | 当前等级                                                      | 已有证据与边界                                                                                                                                                                   |
|-------------------------------------------------|---------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 版本化 IntegrationEvent 与共享 Outbox 映射      | core-supported                                                | JSON、不可变性、稳定 eventType/schema、因果与租户头测试通过。                                                                                                                    |
| Legacy Web 查询、CRUD、MyBatis 业务键与有界填充 | core-supported（已验证路径）                                  | WebMVC 99、MyBatis-Plus 76 及真实 MySQL 15 通过；`ors/keyword/InJson` 仍显式拒绝，不支持原生 OR/JSON 透传。                                                                      |
| Spring + JPA Outbox/Inbox                       | core-supported（MySQL/PostgreSQL；Kafka/RabbitMQ 已验证路径） | H2 竞争/回滚/去重/死信、PostgreSQL 并发认领与唯一键，以及真实 MySQL + Kafka/RabbitMQ Order 端到端通过。                                                                          |
| Spring + JPA ProjectionCommitter                | core-supported（MySQL/PostgreSQL 已验证路径）                 | H2 原子提交、旧位置跳过、并发推进回滚、PostgreSQL 同类故障测试及真实 MySQL + Kafka/RabbitMQ 消费投影通过。                                                                       |
| Quarkus durable 投影                            | core-supported（既有范围）                                    | 修改 ProjectionRunner 后 QuarkusDurableProjectionIT 2 个测试重新执行通过，Panache 全模块 37 个测试通过。                                                                         |
| ESDB IntegrationEventRelay                      | compatible                                                    | 8 个契约测试与 2 个真实 ESDB 容器测试通过；Broker/checkpoint 在测试中为 fake/内存实现，生产需进程外 checkpoint 和单活跃实例或租约。                                              |
| R2DBC Outbox/Inbox、ProjectionCommitter、Relay  | compatible（PostgreSQL + Kafka 已验证路径）                   | 投递 14、EventStore/投影/Relay 36 个测试通过；真实 PostgreSQL 并发/回滚、Kafka callback ACK 与 checkpoint 恢复已验证，生产代码无 `block()`；WebFlux 全应用与多实例调度仍未验收。 |
| 外部 Boot 自动装配                              | compatible                                                    | 29 个目标模块测试通过；默认关闭、条件回退和用户覆盖明确，未据此宣称完整应用或生产环境验收。                                                                                      |

### 保留项与未完成验收

1. **Broker 专项仍有边界**：可靠 Order 已在真实 MySQL + Kafka/RabbitMQ 跑通，但 ACK 超时和 poison-message
   的生产策略未在本次组合链路中逐一注入；不可路由已通过 RabbitMQ mandatory return 验证。
2. PostgreSQL 新组件的并发、回滚和条件提交已通过；尚未另外执行一条 PostgreSQL 版完整 Order 业务链路，不能用组件测试替代未来目标应用验收。
3. R2DBC 已有 PostgreSQL + Kafka 证据，但 WebFlux 全应用链、MySQL R2DBC 方言、多实例调度/互斥与生产背压尚未验证。同步
   `R2dbcEventStore` 和同步位置仓储仍是兼容桥，不得用于 event loop。
4. ESDB Relay 的容器验证使用 fake Broker/内存 checkpoint，尚未执行 ESDB + 真实 Broker 组合；ESDB/R2DBC Relay
   均不内建调度器或分布式锁，生产装配方必须提供持久化 checkpoint 与单活跃实例/条件写机制，消费端必须幂等。
5. Boot 全 Reactor 仍被既有 `ddd4j-boot-web-webflux` 的 `com.github.hiwepy:spring-biz` 缺版本问题阻断；本轮未修改该无关模块，仅两个目标模块的独立
   `verify` 通过。全仓 Java 风格门禁也仍有上述既有债务。
6. 未提交、未推送、未部署；主仓库与 Boot 仓库保持各自独立工作区和原有未提交修改。
