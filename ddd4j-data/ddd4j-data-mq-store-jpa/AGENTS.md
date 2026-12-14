# ddd4j-data-mq-store-jpa

## 业务事务负责追加，派发事务负责领取

两个存储使用宿主提供的 `EntityManager`，通过 `JpaAggregateRepository.requireTransaction` 检查业务事务。Outbox 独立派发由
`executeIndependent` 管理本地事务，Panache 入口保留 JTA 事务校验。`entity/MessageStoreEntity` 继承 JPA 基础模块的
`AuditEntityBase`，只补租户检索列与消息表时钟和列类型映射。数据库生成行 ID，Outbox 按消息标识去重，Inbox 按消费方和消息标识去重。批量
JPQL 不触发实体回调，更新语句必须显式刷新 UTC 毫秒审计时间。

[JpaMQOutboxStore.append](src/main/java/io/ddd4j/data/mq/store/jpa/JpaMQOutboxStore.java) 使用业务方的 `EntityManager`
，要求已有活动事务。这样聚合写入和待发记录可共同提交。随后核心 [MQOutboxDispatcher.dispatch](../../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java)
调用 [JpaMQOutboxStore.claim](src/main/java/io/ddd4j/data/mq/store/jpa/JpaMQOutboxStore.java)
，在独立事务内领取可投递记录并设置租约。发送结束后由当前持有者标记发布或重排。租约超时后，旧持有者不能覆盖新持有者的进度。

接收侧 [JpaMQInboxStore.recordIfAbsent](src/main/java/io/ddd4j/data/mq/store/jpa/JpaMQInboxStore.java) 把“消费方 + 消息
ID”的去重登记放回业务事务。故障排查应分别查业务回滚、领取人的租约和 broker 是否已经接收。数据库实体的状态只回答前两类问题。

提供持久化 inbox 与 outbox 的 JPA 实现。业务事务通过同一个 EntityManager 写入业务数据与待投消息。后台派发者通过租约领取记录，并在收到
broker 确认后更新状态。

[JpaInboxRecordRepositoryImpl](src/main/java/io/ddd4j/data/mq/store/jpa/repository/impl/JpaInboxRecordRepositoryImpl.java)
在消费事务内检查并登记消息。
[JpaOutboxRecordRepositoryImpl](src/main/java/io/ddd4j/data/mq/store/jpa/repository/impl/JpaOutboxRecordRepositoryImpl.java)
负责插入、领取、确认、重排和重放的持久化条件。
两个入口负责选择事务，Outbox 入口根据投递策略决定是否进入死信。只替换事务接入方式时复用同一组仓储。

## 按改动定位源码

| 源码入口                                                                                                  | 维护时关注的行为                                                                                                      |
|-----------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------|
| [JpaMQInboxStore](src/main/java/io/ddd4j/data/mq/store/jpa/JpaMQInboxStore.java)                          | 在消费者事务内按消费方与消息标识登记。重复键与业务事务回滚要区分，否则失败的业务可能被错误跳过。                      |
| [JpaMQOutboxStore](src/main/java/io/ddd4j/data/mq/store/jpa/JpaMQOutboxStore.java)                        | 在业务写入使用的 EntityManager 事务内追加记录。派发端领取后应使用当前持有者更新状态，过期持有者不能完成新租约的记录。 |
| [OutboxRecordEntityMapper](src/main/java/io/ddd4j/data/mq/store/jpa/mapper/OutboxRecordEntityMapper.java) | 核对实体与投递记录之间的状态、尝试次数、时间和消息字段。修映射时保留已落库记录的读取能力。                            |

## 排查顺序

并发领取和租约过期后的更新需观察两个事务的结果。普通数据库往返和 PostgreSQL 并发语义各有对应的用例。

## 存储与运行条件

实体与 [MySQL 建表脚本](../schema/mq-store/mysql/V2026_12_02_1__create_mq_delivery_tables.sql) 共同定义 outbox 和
inbox。两张表用自增 ID 作主键，Inbox 通过消费方和消息标识的唯一键去重。outbox 的状态、可领取时间和租约决定派发器何时可以再次领取。

本地数据库往返与 PostgreSQL 并发领取各有用例。查看 [模块 POM](pom.xml) 中 Surefire 的 Test/IT 包含规则，并区分 H2 和
PostgreSQL 用例是否实际执行。

## 事务与重复交付

| 操作                                   | 应使用的事务                 | 可观察的结果                                             |
|----------------------------------------|------------------------------|----------------------------------------------------------|
| `append`、`recordIfAbsent`             | 调用方已开启的业务或消费事务 | 业务回滚时待发记录或去重记录一并撤销                     |
| `claim`、`markPublished`、`reschedule` | 派发端独立短事务             | 同一记录由当前租约持有者更新，过期持有者的更新返回 false |
| `replay`                               | 独立短事务                   | 从死信状态重新安排投递                                   |

若领取时抛出要求独立事务的异常，检查派发器是否复用了仍有活动事务的 EntityManager。不要把领取和 broker 网络调用放回业务写入事务。

## 已有行为用例

| 要核对的行为                            | 对应用例                                                                                                                                                  |
|-----------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| PostgreSQL 中旧持有者不能更新已过期租约 | [JpaMQDeliveryStorePostgresIT](src/test/java/io/ddd4j/data/mq/store/jpa/JpaMQDeliveryStorePostgresIT.java) · `expiredLeaseRejectsPreviousOwnerOnPostgres` |
| outbox 追加随调用方事务一起回滚         | [JpaMQDeliveryStoreTest](src/test/java/io/ddd4j/data/mq/store/jpa/JpaMQDeliveryStoreTest.java) · `outboxAppendMustJoinAndRollbackCallerTransaction`       |
