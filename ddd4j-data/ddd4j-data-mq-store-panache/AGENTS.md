# ddd4j-data-mq-store-panache

## Quarkus 的事务归属

两个 CDI 入口向 JPA 消息入口提供 [PanacheInboxRecordRepositoryImpl](src/main/java/io/ddd4j/data/mq/store/panache/repository/impl/PanacheInboxRecordRepositoryImpl.java)
和 [PanacheOutboxRecordRepositoryImpl](src/main/java/io/ddd4j/data/mq/store/panache/repository/impl/PanacheOutboxRecordRepositoryImpl.java)。
它们直接继承 Panache 的 `BaseRepositoryImpl`，同时满足 `PanacheAggregateRepository` 和 JPA 消息协议。
插入由 Panache 父类检查 JTA 并持久化。重复键预查和派发条件更新复用 JPA 代码，消息标识仍全局唯一。

两个 CDI 入口分别继承 JPA Inbox 和 Outbox。只用 `isJoinedToTransaction` 判断当前宿主事务，派发通过 Panache 基础层的
`PanacheTransactions.requiringNew` 执行。实体扫描应覆盖 `io.ddd4j.data.mq.store.jpa.entity`。

[模块配置](src/main/resources/META-INF/microprofile-config.properties) 让 Quarkus 索引 `ddd4j-data-jpa`，以识别跨 JAR 的
`AuditEntityBase`。消息模块显式依赖完整 JPA 基础包，保证构建期可解析持久化监听器引用的类型。普通 Panache
仓储继续排除加密模块。不要把这项配置只放在测试资源里。

业务代码直接注入 `PanacheMQOutboxStore`、`PanacheMQInboxStore`。它们使用 CDI 注入的实体管理器代理，由 Quarkus
按当前事务选择持久化上下文。默认持久化单元需要包含 [JPA 消息实体](../ddd4j-data-mq-store-jpa/src/main/java/io/ddd4j/data/mq/store/jpa/entity/)
，多持久化单元应用需确认实体与业务写入绑定到同一单元。

| 操作                                             | 事务行为                                                                                                                                                               |
|--------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `append`                                         | 在宿主的 JTA 事务中与订单一起持久化。无活动事务时拒绝。                                                                                                                |
| `recordIfAbsent`                                 | 登记与消费使用同一事务。重复返回 false，首次并发插入冲突必须让消费回滚重试。                                                                                           |
| `claim`、`markPublished`、`reschedule`、`replay` | [PanacheMQOutboxStore](src/main/java/io/ddd4j/data/mq/store/panache/PanacheMQOutboxStore.java) 用 `QuarkusTransaction.requiringNew()` 挂起外层事务，独立完成每个操作。 |

实体、状态转换、条件更新和租约归 [JPA 消息存储](../ddd4j-data-mq-store-jpa/AGENTS.md)。不得对容器管理的实体管理器启动资源本地事务。Broker
发送、ACK 和调度由宿主与 MQ Core 协作处理。

修改派发时先区分两处职责。`PanacheTransactions.requiringNew` 负责事务挂起和恢复，
[JpaOutboxRecordRepositoryImpl](../ddd4j-data-mq-store-jpa/src/main/java/io/ddd4j/data/mq/store/jpa/repository/impl/JpaOutboxRecordRepositoryImpl.java) 负责消息标识、状态与租约条件。
`expiredLeaseCannotOverwriteNewOwnerAfterOuterRollback` 验证外层事务回滚后，独立事务中的领取仍生效，旧持有者不能覆盖后继者。

## 验证

[PanacheMQStoreTest](src/test/java/io/ddd4j/data/mq/store/panache/PanacheMQStoreTest.java) 启动 Quarkus 和
H2，验证无事务拒绝、外层回滚、去重、未提交不可见、独立派发、死信重放和最终确认。数据库建表沿用 JPA 提供的同一份迁移。
