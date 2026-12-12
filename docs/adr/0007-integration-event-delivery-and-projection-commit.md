# ADR-0007: 集成事件可靠投递与投影条件提交

## Status

Accepted（2026-12-02）

> 相关：ADR-0003（多运行时与单一投影算法）、ADR-0004（统一命令路由）、ADR-0005（EventStore SPI）。
> 实施计划：../superpowers/plans/2026-12-02-reference-scaffold-reliability-optimization.md。

## Context

当前 core 已具有 CommandBus、DomainEvent、EventStore、ProjectionRunner 和 MQ Outbox/Inbox 协调器，但还存在以下边界：

1. `DomainEventPublisher` 同时被用于进程内事件通知与跨进程 MQ 发布，`MQEvent.publish` 无路由时只记录 warn 并返回，无法表达可靠投递结果。
2. 生产源码中没有 `MQOutboxStore` 和 `MQInboxStore` 的通用持久化实现，已有协调器不能单独构成可靠投递闭环。
3. `ProjectionRunner` 先更新视图再保存检查点，core 没有定义两者的原子提交协议；本地 `runningStreams` 不能协调多个应用实例。
4. 早期参考脚手架提供动态查询、通用 CRUD、业务键和延迟事件等便利能力，但也混入 Spring Service Locator、无约束 SQL、弱租户过滤和 best-effort 消息语义，不能原样回灌。
5. JPA 已支持参与调用方事务；Quarkus 已有 durable 投影及回滚测试；R2DBC 已有真实异步 EventStore，但其同步适配器包含阻塞边界，不能共用同一事务模型。

需要一种不破坏现有公共 API、ADR 和多运行时架构的增量方案。

## Decision

### 1. 领域事件与集成事件分离

- `DomainEvent` 继续表达 Bounded Context 内的领域事实，保留实体路径、聚合版本、因果元数据和历史回放语义。
- 新增独立、版本化的 `IntegrationEventEnvelope`，用于跨进程或跨 Bounded Context 的公开事件契约，至少包含 `eventId/eventType/schemaVersion/aggregate/tenant/occurredAt/correlationId/causationId/payload`。
- 公开 `eventType` 使用稳定业务名称，不依赖 Java 简单类名。Application Service 负责 DomainEvent → IntegrationEvent 的映射。
- 原 `DomainEventPublisher`、`MqDomainEventPublisher` 和 Active Record 入口在 `2.0.x` 保留兼容；新的可靠发布路径使用显式结果，不将无路由 warn 当作成功。

### 2. 关系型业务与 Outbox 原子提交，Broker 至少一次

- 首先提供 JPA 的 `MQOutboxStore` 与 `MQInboxStore` 实现，复用现有 `MQOutboxDispatcher` 和 `MQInboxProcessor`。
- Application Service 在同一事务内保存业务状态/领域事件及 Outbox。参与式 EventStore 在 append 后可能清空聚合未提交事件，应用必须在保存前复制待转换事件；失败重试重新加载聚合，不能复用已清理事件的旧实例。
- 事务内不得调用 Broker。Dispatcher 在事务外发送并等待原生 ACK 后，才允许租约持有者确认发布。
- 数据库负责原子 claim、租约到期接管与旧 owner 条件确认。发送成功但确认丢失允许重发，消费方必须幂等。
- Inbox 以 `consumerId + messageId` 去重，去重标记与业务写入必须同事务；失败不 ACK，由 Broker 重投。
- 延迟集成事件使用 Outbox `availableAt`，不把进程内 scheduler 当作持久化延迟保证。

2.0.x 的数据库适配按 `ddd4j-data-mq-store-jdbc`、`ddd4j-data-mq-store-jpa`、`ddd4j-data-mq-store-r2dbc` 独立选用。三个模块与 EventStore 平级，共用 MQ Core 的消息身份、状态和重试策略。业务方可以只使用一张业务表和消息表，启用投递无须配置领域事件存储。JDBC 追加 Outbox、登记 Inbox 时借用宿主的同一条事务连接，由宿主提交或回滚。派发器通过独立数据源领取、确认和重排，在数据库事务结束后才调用 Broker。

两张消息表以自增 `id` 作为行主键。Outbox 以全局 `msg_id` 唯一，Inbox 以 `(consumer_id, msg_id)` 唯一。Outbox 从消息头记录租户，Inbox 记录消费上下文的租户，系统消息可以为空。Outbox 的状态编码固定为 0 待投递、1 已领取、2 已发布、3 已终止。重试按下一次可投递时间查找，已领取的消息按租约到期时间判断接管。Outbox 的逻辑删除行从派发候选中排除，Inbox 保留对已登记消息的去重约束。两表共用五个审计字段。

### 3. EventStoreDB 采用 Relay，不引入 XA

- 领域事件成功追加到 EventStoreDB 后，Relay 按全局 position 读取、映射并等待 Broker ACK，再保存 checkpoint。
- 发送后、checkpoint 前崩溃允许重发，由稳定 messageId 与 Inbox 去重。
- 不承诺 EventStoreDB 与业务数据库或 Broker 的全局恰好一次，也不引入 2PC。

### 4. 投影通过条件提交协议保证关系型一致性

- 保留 `ProjectionRunner` 的公共读取、事件处理、失败不推进及源 `nextEventNumber` 语义。
- 新增窄端口 `ProjectionCommitter`，接收 `streamId/expectedPosition/nextPosition/viewWork`，返回 `COMMITTED / SUPERSEDED / FAILED`。
- 关系型实现必须在同一事务中校验旧位置、更新视图和保存新位置；旧位置已被推进时返回 SUPERSEDED，不能再次执行 viewWork。
- 空过滤结果可以按源位置推进，但不执行 viewWork。
- Quarkus 现有 JTA durable 实现和回滚测试作为参考，不把 JTA 注解本身视为跨实例锁。
- 非事务视图必须通过 `viewName + eventId` 幂等记录或目标唯一键支持重放，不能承诺与关系型检查点原子提交。
- R2DBC 另设响应式提交协议，不能用同步 `block()` 冒充响应式。

### 5. 兼容脚手架以受控方式补回

- 动态旧查询后缀由 Web/ORM 边界的 `LegacyQueryBinder` 转成现有 Lambda/PropertyRef 条件；模型、字段、操作符、排序与 JSON 路径白名单化，不直接透传 `having/groupBy`。
- 通用 CRUD 恢复 update-only、upsert 和批量端口语义；事务边界由应用服务或事务端口明确，不能由逐项循环推断整批原子性。
- 旧 `one/first` 保持兼容，新增 `findExactlyOne` 表达严格唯一查询，不改变既有方法行为。
- 业务键能力放在具体业务仓储/MyBatis 适配器，不扩大 core `Repository`。
- `fills` 继续作为读侧组装扩展点，不与事件投影混淆。
- Boot 自动装配仍在外部 Boot 仓库，使用当前 Boot 支持的配置注册格式；core 不引入 Boot。

### 6. 兼容性与支持等级

- `2.0.x` 中不删除旧 API，不静默改变 CommandBus 的“失败 R 也提交”等既有契约。
- 新可靠性能力以独立端口和 opt-in 装配提供，样例区分简单 CQRS、可靠 Outbox 与 ESDB/Relay。
- 适配器分别声明 `core-supported / compatible / experimental`。SPI 存在不能证明事务、跨实例协调或真实 Broker 验证已完成。

## Consequences

### 正面

- 业务与 Outbox 可在同一关系型事务提交，已提交事件可恢复投递。
- 公开集成事件可以独立演进，不被领域模型的 Java 类型名称绑定。
- 关系型投影在失败与多实例竞争下不会重复执行已被替代的检查点工作。
- 早期脚手架的便利能力得以保留，同时避免把静态容器、无约束 SQL 和弱消息语义扩散到 core。

### 代价与限制

- 需要新增生产持久化、调度、DDL、指标与真实故障测试，不能只提供接口。
- Broker 与外部副作用仍是至少一次；消费方和外部系统必须幂等。
- Spring+JPA 仍是关系型可靠投递的参考路径；ESDB、R2DBC 与外部 Boot 已有实现，但能力等级和验证范围以实施计划中的支持矩阵为准，不能自动宣称等价。
- Relay 的生产调度、多实例互斥、ESDB + 真实 Broker 组合、WebFlux 全应用链及 poison-message 策略仍需按部署目标补齐；MySQL + Kafka/RabbitMQ 的可靠 Order、PostgreSQL 组件故障测试和 R2DBC + Kafka callback ACK 已通过，不能外推为所有后端与运行时等价。

## Alternatives Considered

- **直接复制参考仓库 Model/BaseRepository/DomainEvent**：否决。会把 Spring 和 Service Locator 回灌到 core，并丢失当前 DDD/CQRS/ES 契约。
- **在业务事务内同步发送 MQ**：否决。无法解决提交窗口与 Broker 超时后的双结果问题。
- **使用 XA/2PC 统一数据库与 Broker**：否决。部署与运维成本过高，也不符合现有适配器边界。
- **仅给现有 ProjectionRunner 增加 Spring `@Transactional`**：否决。不能处理多实例旧位置竞争，且会把框架耦合引入 core。
- **直接修改旧 `one/first` 为严格唯一查询**：否决。会静默改变兼容行为；新增严格方法并保留旧行为。
- **一次性为所有 runtime/backend 实现**：否决。先完成 Spring+JPA 的纵向可靠链路，再按同一故障矩阵扩展。

## Verification

实施必须提供以下证据，不能以接口存在、编译成功或 HTTP 200 替代：

1. JPA 业务与 Outbox 原子提交、租约接管、确认丢失、重试/死信/重放测试。
2. Inbox 唯一约束与消费业务回滚测试。
3. 投影视图/检查点失败回滚和双实例 expectedPosition 竞争测试。
4. Kafka/RabbitMQ 原生 ACK、超时、重复投递与 poison-message 测试。
5. Legacy Web 动态条件、CRUD 批量语义、租户与字段白名单回归测试。
6. ESDB Relay 恢复及 R2DBC 非阻塞实现验证（在该阶段实施时）。
7. 现有 CommandBus、EventStore、ProjectionRunner、Quarkus durable 和 DomainEvent 序列化回归无破坏。
