# ddd4j-mq-delivery-r2dbc

## 响应式业务事务怎样交接给派发器

[R2dbcIntegrationEventWriter.append](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcIntegrationEventWriter.java) 把待发记录交给 [R2dbcMQOutboxStore.append](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcMQOutboxStore.java)，沿用调用方传入的 `Connection`。[R2dbcMQInboxStore.recordIfAbsent](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcMQInboxStore.java) 同样要求业务事务，保证去重标识和业务处理共享提交结果。派发端领取、完成和重排使用独立的连接及事务，按记录的持有者更新状态。

[R2dbcIntegrationEventRelay.relayOnce](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcIntegrationEventRelay.java) 提供另一条接入路径。它从检查点读取异步事件流，顺序执行映射、发送和检查点保存。新增 I/O 必须接入返回的 Publisher，让上游能等待完成、观察失败和取消。只创建 Publisher 就向上报告发送成功会改变恢复位置。

提供响应式 inbox、outbox，并支持将事件流映射为等待 broker 确认的集成事件。业务事务中的投递记录、派发租约和事件 relay 的检查点分别有自己的入口。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [R2dbcMQInboxStore](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcMQInboxStore.java) | 核对去重键以及调用方传入连接的事务边界。消费事务回滚后同一消息应有机会再次处理。 |
| [R2dbcMQOutboxStore](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcMQOutboxStore.java) | 与业务写入处于同一事务时，使用接收 Connection 的追加入口。领取、标记已发布和重排均要沿订阅链追到数据库。 |
| [R2dbcIntegrationEventRelay](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcIntegrationEventRelay.java) | 从读取事件追到发布及保存检查点。特别检查发送失败、取消订阅和没有对应集成事件三条路径。 |

## 排查顺序

排查重复或漏投时记录事件位置、outbox 标识和 relay 检查点。创建 Publisher 后还需订阅并成功提交，写入才对其他事务可见。

## 存储与运行条件

业务写入方可通过 [R2dbcIntegrationEventWriter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/main/java/io/ddd4j/mq/delivery/r2dbc/R2dbcIntegrationEventWriter.java) 将集成事件追加到同一连接的 outbox。直接从事件流发布时，relay 等待确认后保存位置。没有匹配到集成事件的记录按跳过路径推进。

先用存储用例区分 SQL、事务和租约问题，再从 relay 用例定位发送、取消和检查点。PostgreSQL 并发用例需要对应的容器环境。测试发现规则见 [模块 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/pom.xml)。

## 区分已存储与已发送

- `R2dbcIntegrationEventWriter` 返回 `STORED_FOR_RETRY` 表示已在调用方连接上执行 outbox 追加。最终是否持久化由该事务的提交结果决定。
- 派发端通过 `ConnectionFactory` 获取连接。若 `markPublished` 或 `reschedule` 返回 false，先检查消息标识、租约持有者和有效期，再决定后续操作。
- 直接从事件流发送的 relay 通过独立端口保存检查点。定位确认失败或取消订阅造成的重读时，检查该位置最后一次保存的时刻。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 发布确认失败后重启仍从原检查点恢复 | [R2dbcIntegrationEventRelayTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/test/java/io/ddd4j/mq/delivery/r2dbc/R2dbcIntegrationEventRelayTest.java) · `failedAckDoesNotSkipEventAndRestartResumesCheckpoint` |
| PostgreSQL 写入与 inbox 随调用事务回滚 | [R2dbcMQDeliveryStorePostgresIT](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/test/java/io/ddd4j/mq/delivery/r2dbc/R2dbcMQDeliveryStorePostgresIT.java) · `postgresWriterAndInboxRollbackWithCallerTransaction` |
| 写入与 inbox 参与同一调用方事务并一同回滚 | [R2dbcMQDeliveryStoreTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-delivery-r2dbc/src/test/java/io/ddd4j/mq/delivery/r2dbc/R2dbcMQDeliveryStoreTest.java) · `writerAndInboxJoinCallerTransactionAndRollbackTogether` |
