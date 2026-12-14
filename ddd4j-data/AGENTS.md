# ddd4j-data 数据适配指南

`ddd4j-data` 解决的是领域模型如何落到具体存储，以及失败后从哪里恢复。订单可以从业务表还原，也可以由一条聚合事件流重放得到。读模型又有自己的恢复需求，同一批订单事件可以分别驱动履约视图和财务视图，两者各自保存进度。为此，Core
定义仓储、事件存储和投影契约，Data 实现模型映射、事件追加、检查点和 MQ 投递状态的持久化，runtime 负责把实现接到容器事务、事件源和调度器。父工件是
`packaging=pom`，包含 17 个子模块，应用按所需能力选择具体 JAR。[模块清单](pom.xml) · [Core 契约](../ddd4j-core/AGENTS.md)

## 四种持久化边界

| 要回答的问题                                 | 以什么为准                                                                                                                                      | 谁决定写入成功                                                                           |
|----------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| 现在这个订单有哪些明细？                     | 业务仓储按领域标识读取当前状态，负责模型与一张或多张业务表的映射                                                                                | 应用用例或宿主事务提交业务表。Mapper 返回、JPA `merge` 或 `flush` 都早于最终提交         |
| 这个聚合为何变成这样？两个副本能否同时更新？ | `EventStore` 在当前租户内用 `(aggregateType, aggregateId)` 标识一条流，`version` 表示流内版本。写入携带读到的 `expectedVersion`                 | 事件后端校验版本并整批追加。JPA、MyBatis 和 MyBatis-Plus 也支持显式加入调用方事务        |
| 这个读模型重启后从哪里继续？                 | `ProjectionPositionRepository` 按投影 `streamId` 记录 `nextEventNumber`，即该投影下一次请求事件源的起点。视图数据由 `ProjectionView` 的实现写入 | 取决于视图写入和检查点更新是否使用同一事务，以及是否按旧位置条件更新                     |
| 哪些消息还要发送，哪个消费者已经处理过？     | Outbox 保存待发消息、租约和重试状态，Inbox 用消费者与消息标识共同去重                                                                           | 追加或登记借用当前业务事务，领取、确认与重排各自提交短事务。数据库提交后由 MQ 派发器发送 |

例如某订单刚写完自己的第 3 个事件，这个事件在全局日志中的 `position` 可以是 108。按订单恢复时读取版本 1 到
3，跨订单消费时按全局位置顺序读取。投影保存的是读取器交回的 **下一起点**
，不能从订单版本或本批匹配的事件数推算。两个独立视图需要独立的检查点标识。[EventStore](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/eventstore/EventStore.java) · [EventChunkReader](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/EventChunkReader.java) · [ProjectionRunner.runOnce](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java)

```mermaid
flowchart LR
    A["业务用例"] --> B["业务仓储 / Repository"]
    B --> C["ORM 和业务表"]
    A -->|同一笔业务事务| O["MQ Outbox 待发记录"]
    M["MQ 派发器"] -->|领取与确认| O
    M -->|事务外发送| K["Broker"]
    A --> D["EventSourcingRepository.add / update"]
    D --> E["EventStore.append 校验聚合版本"]
    E --> F["持久事件历史"]
    F -->|按聚合版本读取| G["loadFromHistory 恢复聚合"]
    F -.->|应用将 readAll 适配成 EventChunkReader| H["ProjectionRunner"]
    P["投影检查点"] -->|下一读取起点| H
    H --> V["ProjectionView 写读模型"]
    H -->|按事件块的下一起点推进| P
```

## 在五套基础模块上扩展存储

`ddd4j-data` 是 Maven 父 POM。每个技术后缀对应一个可独立使用的基础 JAR，事件与消息模块都直接依赖本技术的
JAR。只用普通仓储的应用不应因此加载事件表、Outbox 或 Inbox。

| 基础模块                                                                                                     | 事件和消息实现从哪里获得能力                                                                          | 子模块保留的职责                                                                                                           |
|--------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------|
| [JPA](ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/JpaAggregateRepository.java)                 | 宿主提供 `EntityManager`。`JpaAggregateRepository` 检查活动事务，独立执行时只提交或回滚自己开启的事务 | 事件实体继承 `TenantAwareEntity`，流版本和全局位置各有唯一约束。消息继承 `AuditEntityBase`，沿用消息表的生成主键和去重约束 |
| [MyBatis](ddd4j-data-mybatis/src/main/java/io/ddd4j/data/mybatis/transaction/MybatisTransactions.java)       | `MybatisTransactions<T>` 注册 Mapper，区分借用会话和自建会话                                          | `mapper/` 放事件追加、检查点更新和消息条件 SQL。消息 XML 跟随 Mapper 包路径                                                |
| [MyBatis-Plus](ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/repository/MapperSession.java) | `MapperSession.current` 从业务 Mapper 取会话，与聚合仓储使用相同的代理解析                            | Plus 入口继承对应 MyBatis 存储。租约、版本检查和保存点沿用一份 SQL，不能重新打开业务会话                                   |
| [Panache](ddd4j-data-panache/src/main/java/io/ddd4j/data/panache/transaction/PanacheTransactions.java)       | `PanacheTransactions` 区分宿主的 JTA 写入和需要挂起外层事务的操作                                     | 事件使用 `entity/` 下的 Panache 实体。消息继承 JPA 实现，CDI 注入事务作用域代理，派发由 Narayana 独立提交                  |
| [R2DBC](ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/transaction/R2dbcTransactions.java)               | `R2dbcTransactions` 校验连接、管理独立事务与取消清理，`R2dbcStatements` 执行语句和绑定空值            | 异步事件追加与消息派发沿 Publisher 返回结果。消息模块的 `relay/` 按 Broker 确认推进读取位置                                |

JPA 事件仓储继承 `BaseRepositoryImpl`，复用条件查询、计数、插入及行到快照的映射。它按作用域登记类型，不能将持有某个事务
`EntityManager` 的实例注册为全局仓储。追加需要校验流版本并分配全局位置。禁止用通用更新、删除或逻辑删除改写历史。MQ
的租约、去重和投影检查点各自保留独立契约。

### 事件和消息怎样复用基础仓储

审查新增适配器时从入口构造器追到写入语句。以 Plus 发件箱为例，下面两条继承关系必须同时成立。只检查 Maven
依赖会漏掉入口仍然构造原生仓储的问题。

```mermaid
classDiagram
    MybatisAggregateRepository <|-- MybatisPlusOutboxRecordRepository
    MybatisAggregateRepository <|.. AbstractMybatisAggregateRepository
    AbstractMybatisAggregateRepository <|-- BaseRepositoryImpl
    BaseRepositoryImpl <|-- MybatisPlusOutboxRecordRepositoryImpl
    MybatisPlusOutboxRecordRepository <|.. MybatisPlusOutboxRecordRepositoryImpl
    MybatisPlusMQOutboxStore ..> MybatisPlusOutboxRecordRepositoryImpl : 按会话创建
    MybatisPlusOutboxRecordRepositoryImpl ..> OutboxRecordMapper : 共用条件 SQL
```

图中 `MybatisAggregateRepository` 和 `BaseRepositoryImpl` 均来自 `io.ddd4j.data.mybatisplus`。MyBatis、Plus、Panache、R2DBC
的事件、Inbox、Outbox
共 12 个具体仓储都使用本技术的父类，显式绑定记录、行、查询和主键。`Scope.STORAGE` 只登记基于 Class 的映射，不接管同名业务模型、不发布全局实例。
业务操作继续走普通仓储。专用仓储分别执行版本校验、消费去重和租约条件更新，调用继承的通用更新或删除会被拒绝。投影检查点继续按
Core 的位置契约处理。

[构建产物检查](../scripts/verify-data-store-foundations.py)核对生产类的直接父类型、完整泛型、构造调用与父类写入。
[行为报告](../scripts/verify-jpa-repository-reports.py)另查共表、回滚、去重、并发派发及受限操作的具名用例。

### 2.0.x 迁包与验收

每个框架的事件与投影都归入 `io.ddd4j.data.event.store.{framework}`。原 `io.ddd4j.data.projection.*` 下的检查点仓储迁入
`repository.impl`，实体归入 `entity`，提交器与事件入口同级。更新 import、实体扫描、`persistence.xml` 及按类名配置的注入点后重新编译。
消息入口在 `io.ddd4j.data.mq.store.{framework}` 下。业务侧继续调用各自的 Inbox 和 Outbox，避免直接操作租约表。
仅使用 JPA 检查点的宿主按类型注册
`ProjectionPositionEntity`，避免扫描整个实体包时额外加载事件映射。

| 根包                                                                                    | 子包及类型                                                                                                                                                               |
|-----------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [`io.ddd4j.data.event.store.jpa`](ddd4j-data-event-store-jpa/AGENTS.md)                 | 根包提供 `JpaEventStore` 与 `JpaProjectionCommitter`。`entity` 放事件实体、复合主键及检查点实体。`repository` 定义事件仓储接口，`repository.impl` 放事件与检查点仓储实现 |
| [`io.ddd4j.data.event.store.mybatis`](ddd4j-data-event-store-mybatis/AGENTS.md)         | `repository.impl` 中的两套仓储分别绑定 `EventMapper` 与 `PositionMapper`。事件行放在 `entity`                                                                            |
| [`io.ddd4j.data.event.store.mybatisplus`](ddd4j-data-event-store-mybatisplus/AGENTS.md) | 事件入口和检查点仓储从业务 Mapper 获取会话，事件使用 Plus 仓储，检查点沿用原生仓储，两者共享原生 SQL                                                                     |
| [`io.ddd4j.data.event.store.panache`](ddd4j-data-event-store-panache/AGENTS.md)         | `entity` 放事件、复合主键与位置实体。`query.StoredEventQuery` 绑定租户和流标识，`repository.impl` 负责 JPQL 与 CDI 检查点仓储                                            |
| [`io.ddd4j.data.event.store.r2dbc`](ddd4j-data-event-store-r2dbc/AGENTS.md)             | 异步事件入口向仓储传入订阅所用连接，`R2dbcProjectionCommitter` 让视图与检查点共用单次提交                                                                                |
| [`io.ddd4j.data.mq.store.jpa`](ddd4j-data-mq-store-jpa/AGENTS.md)                       | `entity` 放消息行，`mapper` 还原投递记录，`repository.impl` 执行去重和条件更新。UTC 审计时间用 `LocalDateTime`，删除标记用 `byte`，租约和投递时间用 `Instant`            |
| [`io.ddd4j.data.mq.store.mybatis`](ddd4j-data-mq-store-mybatis/AGENTS.md)               | `repository.impl` 管理去重保存点和条件领取。`mapper` 中的两个接口分别加载同名 XML。状态和消息头映射归 `OutboxRecordEntityMapper`                                         |
| [`io.ddd4j.data.mq.store.mybatisplus`](ddd4j-data-mq-store-mybatisplus/AGENTS.md)       | 两个入口创建 Plus 记录仓储，借用业务会话执行追加和去重，派发时重新绑定独立会话                                                                                           |
| [`io.ddd4j.data.mq.store.panache`](ddd4j-data-mq-store-panache/AGENTS.md)               | CDI 注入持久化上下文，Panache 仓储复用 JPA 消息实体和条件更新。派发挂起外层 JTA 事务                                                                                     |
| [`io.ddd4j.data.mq.store.r2dbc`](ddd4j-data-mq-store-r2dbc/AGENTS.md)                   | `repository.impl` 在指定连接上读写，`mapper` 解码 Outbox 行。事件转发、发送与检查点接口保留在 `relay`                                                                    |

在仓库根目录运行 `python3 -m unittest discover -s scripts -p test_data_store_matrix.py` 核对十个模块的目录、BOM 和依赖方向。
Maven 编译后运行 `python3 scripts/verify-data-store-foundations.py` 核对生产入口的基础类型与仓储调用。
集成回归后用 `python3 scripts/verify-jpa-repository-reports.py` 检查共表续写、租户隔离、检查点竞争、消息回滚与旧租约失效等具名用例。
缺报告、跳过用例或测试失败均阻断验收。

## 独立选择消息存储

MQ Core 的 `MQOutboxStore`、`MQInboxStore` 和派发器定义同步投递协议。下列五个工件与事件存储平级，按业务写入使用的事务资源选择。普通
CRUD 应用可以直接接 Outbox，无需先接事件溯源。R2DBC 提供原生响应式入口。

| 工件                                                               | 写入与派发                                                                                                          |
|--------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| [MyBatis 消息存储](ddd4j-data-mq-store-mybatis/AGENTS.md)          | 用业务 `SqlSession` 执行追加和去重。派发使用同一数据源的独立会话。                                                  |
| [MyBatis-Plus 消息存储](ddd4j-data-mq-store-mybatisplus/AGENTS.md) | 从 `BaseMapper` 代理取得业务会话，沿用 MyBatis 的条件更新和租约规则。                                               |
| [Panache 消息存储](ddd4j-data-mq-store-panache/AGENTS.md)          | CDI 注入事务作用域的实体管理器。追加和登记跟随业务事务，Narayana 为派发开启新事务。                                 |
| [JPA 消息存储](ddd4j-data-mq-store-jpa/AGENTS.md)                  | 追加使用业务 EntityManager；Spring Runtime 提供事务绑定的 writer、Inbox 与派发接线。                                |
| [R2DBC 消息存储](ddd4j-data-mq-store-r2dbc/AGENTS.md)              | 响应式追加与去重使用传入的连接，短事务通过 ConnectionFactory 获取新连接。仅选择从已持久化的事件流转发时才用 Relay。 |

## 五种普通业务表适配

JPA、MyBatis、MyBatis-Plus、[Panache](ddd4j-data-panache/AGENTS.md) 和 [R2DBC](ddd4j-data-r2dbc/AGENTS.md)
都服务于当前业务状态。应用按数据库访问方式选择一个基础工件，业务所有的表和事务由宿主定义。五种适配共用五个审计字段和订单表验收用例。前四种使用同步聚合仓储，R2DBC
保持响应式事务和数据访问链路。

普通单表业务仓储可以只声明泛型，类体为空。MyBatis 与 MyBatis-Plus 由宿主装配 Mapper；JPA、Panache 和 R2DBC 在宿主事务中使用
`BaseRepositoryImpl.bind(仓储类型, 原生资源, tenantId)` 创建实例。同步的事务局部仓储可用 `withRepository(...)` 让
`Query.first()/page()` 和 `aggregate.update()` 在同一作用域执行。R2DBC 直接组合 `repo.findFirst(query)`、
`repo.page(query)` 与 `repo.updateById(model)`
返回的发布者。[JPA](ddd4j-data-jpa/AGENTS.md) · [Panache](ddd4j-data-panache/AGENTS.md) · [MyBatis](ddd4j-data-mybatis/AGENTS.md) · [MyBatis-Plus](ddd4j-data-mybatisplus/AGENTS.md)

五套仓储继承 [AbstractAggregateRepository](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/AbstractAggregateRepository.java)
。JPA、Panache、R2DBC 依次声明 `<M, P, Q, ID>`，两种 MyBatis 实现在最前面多一个 Mapper 类型。公共基类按实际子类解析和缓存四种类型，适配器完成装配后调用
`registerToRegistry()`。R2DBC 内部的 RowMapping 直接接收模型、行类型和主键类型。仅使用 CRUD 时可声明 `Query<M>`
，公共查询基类不写入业务查询索引。

同一模型只有一个业务查询时自动登记。多个仓储为同一模型声明不同 Q 时，宿主在创建仓储前指定默认查询，例如
`RepositoryRegistry.registerDefaultQuery(Work.class, ConfigQuery.class)`。通用控制器仍按模型名取得
ConfigQuery，TechnicianQuery 可反向查找 Work。漏配时第二个不同的 Query 会触发注册异常。若只是将不同条件传给同一仓储，无需为每个条件再注册一个仓储。

实例可见范围取决于宿主。MyBatis、MyBatis-Plus 以及显式传入 EntityManager 的 JPA 构造器沿用全局注册，宿主应提供能按当前事务解析资源的代理。通过
`bind` 创建的 JPA 和 Panache 实例在 `repo.withRepository(query::list)` 内按模型解析，退出时恢复原绑定。R2DBC
可以直接调用仓储，也可在响应式链末端使用 `.contextWrite(repo::withRepository)`，上游用
`R2dbcAggregateRepository.repositoryForQuery(OrderQuery.class, Orders.class)` 获取当前订阅的仓储。同步注册表不能持有固定租户或响应式连接。

查询子类声明与领域属性同名的字段即可筛选。例如 `configCode` 对应等值条件，`idIn` 对应一组主键。只有匹配领域属性且有值的字段才参与筛选，已有
Lambda 条件继续生效。分页和计数使用数据库中的匹配记录；需要关联时，调用方用 `fills("appointment")` 请求，技师仓储在 `fill`
中收集本页预约 ID，批量查回并挂到对应技师。响应式实现返回 `Mono<Void>` 将这次关联查询接入同一事务。必须加载步骤的模板或有业务开关的分类查询可覆盖
`shouldFill()`，普通查询沿用默认行为。单表计数、求和与分组用 `selectCount`、`selectSum`、`groupBy` 在数据库中完成，走
`map/maps`
，不触发实体回填。见[工单逐项迁移示例](../REFACTOR_MIGRATION.md#workorder-queries)。[查询字段契约](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/Query.java) · [MyBatis-Plus 工单场景](ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatisplus/repository/WorkorderQueryContractTest.java)

[工单迁移与回归入口](../REFACTOR_MIGRATION.md#bmgw-2x)覆盖四个容易改变查询结果的约定。

- `keyword("cityLike,serviceCityLike", city)` 与 `setOrs(...)` 产生同一组备选条件。读页、计数和条件写入都按“租户与活动行
  AND 普通条件 AND（备选一 OR 备选二）”执行。自定义仓储同时消费 `getWhereConditions()` 和 `getOrConditions()`。
- 普通行查询用 [QueryOrder](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/QueryOrder.java) 解析显式排序或 PO 的
  `@OrderBy`。业务用 `orderBy("service_duration_desc")` 或 Lambda 选择顺序，适配器负责解析真实字段、稳定分页。默认顺序只影响这次读取。
- 同步聚合的 `save(list)` 委托仓储的 `saveOrUpdateBatch`，`update(list)` 委托 `updateBatchById`。仓储的 `saveBatch`
  保持纯新增。事务由宿主完成，批量失败时让异常向外传播。
- 局部修改按业务条件限定目标。JPA、Panache 和 R2DBC 的绑定仓储拒绝空筛选，跳过未提供的字段、基础类型默认值、主键和租户等受管属性。显式写入零或
  false 用包装类型。原生 MyBatis 审核 Mapper 的更新列，Plus 审核字段策略与作用范围。

仓储按聚合类型提供 `save`（新增）、`getById`、`updateById`、`saveOrUpdate`、`removeById`。批量操作使用 `saveBatch`、`listByIds`、
`updateBatchById`、`saveOrUpdateBatch`、`removeByIds`。新增返回带主键的模型，查询或更新缺失时同步返回 null，响应式返回空信号。同步查询也可用
`getOptById`。聚合实例原有的 `order.save()`
保留保存或更新语义。[同步聚合契约](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/AggregateCrudRepository.java)

操作持久化行时直接调用仓储的 `insertData(row)`、`findDataById(id)`、`updateDataById(id, row)`、`deleteDataById(id)`
。更新以显式传入的 `id` 为准。查询和更新未命中时，同步适配器返回空 `Optional`，R2DBC 返回空 `Mono`
。删除返回实际命中行数。[JPA 行操作](ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/impl/BaseRepositoryImpl.java) · [R2DBC 行操作](ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/repository/R2dbcAggregateRepository.java)

R2DBC 的单表业务仓储从子类泛型识别聚合、持久化对象、默认查询和主键，宿主只需绑定当前事务资源与租户。例如 `TradeOrderPO` 对应
`trade_order`，非约定表名用 Jakarta Persistence 的 `@Table(name = "…")`。可无参重建的单表聚合也能直接充当行类型。直接持久化聚合沿用标准订单的五个审计字段。使用独立
PO 时，创建和更新审计取自身及父类声明的字段。两种方式的读、改、删均按租户和活动行过滤，默认列为 `tenant_id`、`deleted`
。不可变聚合的构造和订单明细的写入由业务仓储扩展。[R2DBC 接入示例](ddd4j-data-r2dbc/AGENTS.md)

写入参与调用方事务。更新只写各框架映射声明可写的业务字段和更新审计。显式清空可空列时，MyBatis 的 SQL 要绑定该参数，MyBatis-Plus
的该字段要允许写入 null。实体映射及 Mapper
继续负责表、租户和删除策略。[持久化适配规格](../docs/superpowers/specs/2026-12-12-data-business-persistence-adapters.md)

## 聚合仓储怎样保存当前状态

业务可以直接调用自己的仓储端口。选择 Core 的 `AggregateRoot.save()` 便利入口时，调用经 `RepositoryRegistry`
按聚合类型找到已注册的仓储。Core `Repository` 的基本契约是 `findById` 与 `save`，条件查询、批写和分页要看具体适配器和业务映射。以下三个
`save`
都处理当前状态，领域事件的追加与发布各有独立入口。[AggregateRoot](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java) · [Repository](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/Repository.java)

| 子模块                                                                                                                              | 模型与存储的交界                                                                                                                                                                                                                                               | 调用方要承担的工作                                                                                                                                                                                                                                                             |
|-------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [ddd4j-data-jpa](ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/JpaAggregateRepository.java)                             | `JpaAggregateRepository` 定义接口，`AbstractJpaAggregateRepository` 负责通用查询与映射，`BaseRepositoryImpl` 提供行读写与租户绑定。读取走 `EntityManager.find → toModel`，新增走 `toPersistenceObject → persist → toModel`。同包还有 ID 生成策略与租户实体基类 | 提供实体映射、匹配的主键与事务内的 `EntityManager`。批量保存末尾的 `flush` 仍由外层决定提交或回滚                                                                                                                                                                              |
| [ddd4j-data-mybatis](ddd4j-data-mybatis/src/main/java/io/ddd4j/data/mybatis/repository/MybatisAggregateRepository.java)             | 普通仓储继承 `BaseRepositoryImpl`，使用 Mapper 的无参 `selectList` 和结果映射生成条件查询、分页及计数。跨表或分组查询可覆盖 `selectRows/countRows`                                                                                                             | 业务 Mapper 用注解或 XML 声明表、可见行及按主键删除的 SQL。宿主提供当前事务的 Mapper，长生命周期仓储使用能跟随事务的 Mapper 代理                                                                                                                                               |
| [ddd4j-data-mybatisplus](ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/repository/MybatisAggregateRepository.java) | 同名仓储使用 Plus `BaseMapper` 和 Wrapper。保存后将 PO 对应的结果回填到传入聚合并返回该实例。`AggregateQueryResultFiller` 负责查询结果的关联回填                                                                                                               | 安装对应 Plus 配置器和 Mapper，沿用宿主会话与事务。Guice 的 `GuiceMybatisModule` 就在建立 `SqlSessionFactory` 时安装该配置器，并把取得的 Mapper 交给注册的仓储。[Guice 装配](../ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceMybatisModule.java) |

原生 MyBatis 使用 `io.ddd4j.data.mybatis`，Plus 使用 `io.ddd4j.data.mybatisplus`。按业务 Mapper 类型选择宿主装配。Plus
存储通过原生存储复用 SQL，不要因此再装配一遍原生拦截器。[两种 MyBatis 的集成与迁移约定](README-mybatis-integration.md)

**订单样例给出了业务事务的实际边界。** `CatalogService.place` 把用例交给 `TradeSession.Transactions.execute`。在
`ddd4j-sample-order-jdbc` 中，`CatalogDatabase.open` 建立原生 MyBatis 配置，执行回调时打开租户作用域与
`openSession(false)`，把该会话的 `CatalogMapper` 交给 `MybatisRepositories`。`session.orders().save` 在同一会话写入
`trade_order` 和 `trade_order_item`，回调成功后才 `session.commit()`。这里复用的是 Data
的配置器和租户上下文，主从表映射由样例自己的仓储实现。[应用用例](../ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java) · [会话与事务](../ddd4j-samples/ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java) · [订单与明细写入](../ddd4j-samples/ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/persistence/MybatisRepositories.java)

`place` 在事务返回后才调用 `publisher.publish(new TradeOrderPlaced(committed))`。发布失败时订单已提交。显式注入集成事件
writer 后，`place` 还会在事务回调 **内部**调用 `eventWriter.append` 写 Outbox。要让 Outbox 与订单一同回滚，writer
须使用同一业务事务的资源。样例默认装配使用三参数 `CatalogService`，没有配置这个
writer。[默认装配](../ddd4j-samples/ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java) · [MQ 投递边界](../ddd4j-mq/AGENTS.md)

## 事件存储怎样保护一次追加

按历史恢复聚合的算法只有一份，在 Core 的 `DefaultEventSourcingRepository`。Data 的五种实现接在 `EventStore`
端口后面。后端负责期望版本、整批持久化、事件载荷与读取顺序，聚合怎样应用事件由领域模型决定。[事件溯源仓储实现](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/DefaultEventSourcingRepository.java)

五种适配器在同一张 `DDD4J_EVENT_STORE` 上读写。`(tenant_id, id)` 定位一行，
`(tenant_id, aggregate_type, aggregate_id, version)` 保护租户内的历史。`aggregate_id` 保留 `asTypedString()` 的类型前缀。
`position` 在所有租户间唯一，`readAll` 只能读取当前租户的事件。例如租户 A 读到位置 1、3，下一次读取从 4 开始。切换租户时必须切换投影或
Relay
的检查点标识。[共表契约与存量迁移](schema/event-store/README.md) · [五种实现交替追加同一条流](ddd4j-data-event-store-panache/src/test/java/io/ddd4j/data/event/store/panache/SharedEventTableTest.java)

- **新建**时，`add` 取得聚合的待提交事件，以 `expectedVersion=0` 追加到空流。
- **恢复与更新**时，`read(id)` 按流内版本升序取回事件，`read(id, version)` 读取闭区间 `[1, version]`，然后通过
  `loadFromHistory` 恢复并记录这一个聚合实例的加载版本。`update` 用该版本追加，两个同 ID
  实例保留各自的版本。对于从未被本仓储跟踪的实例，当前实现回读流的最新版本，这条路径无法发现外部快照原本已过期。
- **失败和重试**取决于追加结果。版本落后时按 `AggregateVersionConflictException` 处理，重新加载后再作业务决定。仓储在
  `append` 返回后才清除待提交事件、推进实例的内存版本。若 `append` 参加外层事务而外层随后回滚，重试应重新加载聚合，沿用旧实例会丢失已经清掉的待提交事件。

| 事件存储子模块                                                                                                                          | 追加在哪里提交                                                                                                                                                                                               | 影响选型的实现细节                                                                                                                                                                                                                                             |
|-----------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [ddd4j-data-event-store-jpa](ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java)                 | 默认构造使用独立的资源本地事务，非空追加要求入口没有活动事务。`participating` 要求已有本地事务，失败标记 rollback-only。`participatingManaged` 要求 EntityManager 已加入宿主事务，失败调用传入的回滚标记回调 | 两种参与模式都只 `flush`，最终提交归外层。业务实体、事件和关系库 Outbox 要一起提交，须使用同一事务绑定的资源。JPA 实体、版本查询和全局位置分配在 `event.store.jpa`                                                                                             |
| [ddd4j-data-event-store-panache](ddd4j-data-event-store-panache/src/main/java/io/ddd4j/data/event/store/panache/PanacheEventStore.java) | 普通构造器自行开启本地事务。`managed` 每次尝试都开启独立 JTA 事务。                                                                                                                                          | 位置唯一约束竞争有受限重试。需要与宿主 JTA 一起提交时，使用 [JpaEventStore.participatingManaged](ddd4j-data-event-store-panache/src/test/java/io/ddd4j/data/event/store/panache/JpaManagedParticipationIT.java)。                                              |
| [MyBatis](ddd4j-data-event-store-mybatis/AGENTS.md)                                                                                     | 工厂模式每批独立提交。会话模式要求已建表并由业务统一回滚。                                                                                                                                                   | 流版本检查与整批追加在同一会话。全局位置唯一冲突只有在独立模式下才能重新分配并整批重试。                                                                                                                                                                       |
| [ddd4j-data-event-store-r2dbc](ddd4j-data-event-store-r2dbc/src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcAsyncEventStore.java)    | `R2dbcAsyncEventStore` 在订阅时向 `ConnectionFactory` 借连接，自行开启并提交追加事务，错误或取消时回滚、释放连接                                                                                             | 响应式调用使用 `AsyncEventStore`。同工件的同步 `R2dbcEventStore` 委派后调用 `.block()`。追加 API 与下文接收当前连接的投影视图回调具有不同的事务边界。[同步桥](ddd4j-data-event-store-r2dbc/src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcEventStore.java) |
| [MyBatis-Plus](ddd4j-data-event-store-mybatisplus/AGENTS.md)                                                                            | 传入业务 `BaseMapper` 时参与它的会话，传工厂时独立提交。                                                                                                                                                     | 沿用 MyBatis 表与事件映射。宿主的业务租户插件需区分基础设施表与业务表。                                                                                                                                                                                        |

`read(type, id, fromVersion, toVersion)` 按聚合版本读取，`readAll(fromPosition, limit)` 从 **包含起点**
的全局位置读取。若用持久事件驱动投影，应用通过 `EventChunkReader` 把存储位置、事件过滤和下一起点映射成 `EventChunk`
。引入某个事件存储 JAR
只提供后端实现，选择哪条流、怎样构成视图批次仍取决于读取器。[事件存储契约](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/eventstore/EventStore.java) · [事件块](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/EventChunk.java)

## 投影的检查点与视图在哪里一起提交

`ProjectionRunner.runOnce(view)` 先按 `view.getStreamId()` 向 `ProjectionService` 取位置。`DefaultProjectionService`
将缺行解释为 0。Runner 从这个起点调用 `EventChunkReader.read`，将返回的事件交给视图，并使用事件块给出的 `nextEventNumber`
。即使过滤后的块没有匹配事件，源游标也可能前进。Runner
的同流互斥只在当前实例内生效。[位置服务](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/DefaultProjectionService.java) · [运行器](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java)

- **仅配置位置仓储。** Runner 先执行 `view.handleEvents`，下一位置大于旧位置时再调用 `updateProjectionPosition`
  。两步各自提交时，视图成功但位置保存失败会让同一批在重启后再次处理。需要幂等视图，或让外层事务覆盖两步。把位置归零只改变读取起点，已有视图如何清理或覆盖由视图实现决定。
- **配置同步条件提交器。** Runner 将 `streamId、旧位置、下一位置、视图回调` 一起交给 `ProjectionCommitter.commit`。JPA
  实现在执行视图前检查旧位置，已被其他执行者推进则返回 `SUPERSEDED`
  并跳过视图。新流用唯一键插入首行，已有流用带旧位置的条件更新。视图执行后条件更新落空会抛异常，外层须回滚。只有写进同一事务的视图数据能随检查点回滚，已发送的消息或已修改的进程内
  Map
  不在其中。[Core 提交契约](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionCommitter.java) · [JPA 条件提交](ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitter.java)

| 后端与接入方           | 检查点由谁保存                                                                                                                                                                                                                            | 与视图共同提交的条件                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
|------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| JPA / Spring           | Data 的 `EntityManagerProjectionPositionRepository` 读写 `ProjectionPositionEntity`，`JpaProjectionCommitter` 要求已有活动事务。Spring 的 `SpringProjectionCommitter` 用 `TransactionTemplate` 取得事务绑定的 EntityManager 再委派给 Data | 位置服务与提交器须读写同一份检查点，视图也要使用该事务。原生 Spring 的 `SpringProjectionConfig` 使用应用提供的 Runner。同工作区的 Boot 工件 `ddd4j-boot-core` 在 `ddd4j.projection.durable.enabled=true` 且有实体工厂、事务管理器、位置服务和读取器时装配带提交器的 Runner。[位置仓储](ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/repository/impl/EntityManagerProjectionPositionRepository.java) · [Spring 提交器](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/projection/SpringProjectionCommitter.java) · [Spring 调度装配](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/config/SpringProjectionConfig.java) |
| Panache / Quarkus      | 配置 `ddd4j.quarkus.cqrs.projection.position-store=panache` 时，CDI 启用 `QuarkusProjectionPositionRepository`，写操作使用 Jakarta `@Transactional`                                                                                       | durable 模式的 `QuarkusProjectionRunner.runOnce` 通过 CDI 在整次运行外开启或加入 JTA，参与同一 JTA 的视图写入和位置更新可以一同回滚。Runner 使用三参数构造，未装配按旧位置比较更新的提交器；多实例并发仍要单独协调。[Panache 位置仓储](ddd4j-data-event-store-panache/src/main/java/io/ddd4j/data/event/store/panache/repository/impl/QuarkusProjectionPositionRepository.java) · [Quarkus 运行入口](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionRunner.java)                                                                                                                                                                        |
| MyBatis / MyBatis-Plus | `MybatisProjectionPositionRepository` 与 `MybatisPlusProjectionPositionRepository` 使用 `ddd4j_projection_position` 保存下一位置，支持归零、删除和重启恢复。                                                                              | 与视图共用会话时由调用方提交。普通 `save` 不比较旧位置，多个竞争者仍需额外协调。                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| R2DBC                  | `R2dbcProjectionPositionRepository` 提供响应式位置读写与阻塞式 Core 桥，普通保存使用 H2 风格的 MERGE。`R2dbcProjectionCommitter.commit` 另提供返回 `Mono` 的条件提交 API                                                                  | 提交器借一条连接开启事务，调用 `viewWork.apply(connection)` 后在同一连接条件推进位置，错误或取消时回滚。视图必须使用传入连接并把写操作串入返回的 Mono。它由响应式调用方显式组合，不能作为同步 Runner 的第四个构造参数。[R2DBC 位置仓储](ddd4j-data-event-store-r2dbc/src/main/java/io/ddd4j/data/event/store/r2dbc/repository/impl/R2dbcProjectionPositionRepository.java) · [响应式提交器](ddd4j-data-event-store-r2dbc/src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcProjectionCommitter.java)                                                                                                                                                                                      |
| MQ 同步转发            | [MQ Core 的 Relay](../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/IntegrationEventRelay.java) 使用宿主实现的 `RelayCheckpointStore` 记下待转发的下一位置。                                                               | 无映射或已获 ACK 时推进。发送后保存失败会重读，消费端仍需按消息标识去重。                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |

**同一订单有两种可以对照阅读的读侧入口。** 样例的 `CatalogApi.project → CatalogOrderView.rebuild`
按租户与订单号重新查询已提交订单，覆盖内存中的快照。持久化路径可以从集成用例 `ReliableOrderEndToEndTest.consumePayload`
追踪。它在外层 Spring 事务中先由 `MQInboxProcessor` 去重，再调用带 `SpringProjectionCommitter` 的
Runner。视图通过共享实体管理器写订单投影行，因此
Inbox、视图和检查点能随同一事务提交或回滚。[快照入口](../ddd4j-samples/ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java) · [快照重建](../ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/projection/CatalogOrderView.java) · [集成用例源码](../ddd4j-samples/ddd4j-sample-order-application/src/test/java/io/ddd4j/sample/order/app/integration/ReliableOrderEndToEndTest.java)

## 加密、外部数据与操作日志接在哪一层

| 子模块                                                                                                           | 包职责和已存在的调用路径                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
|------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [ddd4j-data-crypto](ddd4j-data-crypto/src/main/java/io/ddd4j/data/crypto/provider/DefaultCryptoProvider.java)    | `annotation` 描述加密字段等元数据，`provider` 按类型选择 `strategy` 中的本地、无加密或 FLKSEC 策略，`handler` 提供字段转换。JPA 实体选择 `JpaEncryptFieldListener` 后，写入、更新前调用字段加密，加载后解密。监听器的无参入口用 `ServiceLoader` 查找策略，缺少服务注册时会跳过字段处理。Guice 的策略绑定和 Boot 的 provider 装配是另外的入口，单有一个 DI Bean 不等于 JPA 的 SPI 已注册。两种 MyBatis 配置器使用各自上游增强库的加密处理器。[JPA 实体监听器](ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java) · [Guice 策略绑定](../ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCryptoModule.java)                                   |
| [ddd4j-data-external](ddd4j-data-external/src/main/java/io/ddd4j/data/external/region/NestedRegionTemplate.java) | `geo/region/weather` 提供定位、地区与天气查询，`sequence` 封装 Snowflake，`sys` 采集主机/JVM 信息。Boot 的 `Ddd4jExternalAutoConfiguration` 把缓存及地区提供方交给 `NestedRegionTemplate`。它先按地区码解析，再按 IP 查缓存、本地 IP 库，必要时才查远端。`WeatherTemplate.getWeather` 同样先查缓存，成功取得天气后写回。这些调用读取外部数据，不能随订单事务回滚。[天气与缓存](ddd4j-data-external/src/main/java/io/ddd4j/data/external/weather/WeatherTemplate.java) · [序列号生成](ddd4j-data-external/src/main/java/io/ddd4j/data/external/sequence/GlobalSequence.java)                                                                                                                            |
| [ddd4j-data-logs](ddd4j-data-logs/src/main/java/io/ddd4j/data/logs/aspect/ApiOperationLogAspect.java)            | 启用切面后，`aspect.ApiOperationLogAspect.aroundMethod` 围绕带 OpenAPI `@Operation` 的调用，将开始、返回与异常交给 `ApiOperationLogProvider`。默认实现写访问日志。请求 ID、URI、IP 来自 `ApiOperationLogRequestContext`，WebMVC 通过 SPI 提供 Servlet 适配；Guice 可单独绑定 provider。访问日志记录 API 调用结果，业务数据的提交依据仍在事务管理器。[请求上下文 SPI](ddd4j-data-logs/src/main/java/io/ddd4j/data/logs/ApiOperationLogRequestContext.java) · [WebMVC 实现](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/logs/WebMvcApiOperationLogRequestContext.java) · [Guice 绑定](../ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceLogsModule.java) |
