# ddd4j-data-mq-store-mybatis

## 订单与消息使用同一个会话

两个记录接口继承原生 `MybatisAggregateRepository`。实现均直接继承 `BaseRepositoryImpl`。
`InboxRecordOperations.withSavepoint` 在当前连接处理重复键和批处理计数，`OutboxRecordOperations.claimBatch`
只回读本次成功领取的消息。两者也供 Plus 仓储使用。

入口按操作选择业务会话或独立派发会话。仓储在会话有效期内完成实际读写。

- [MybatisInboxRecordRepositoryImpl](src/main/java/io/ddd4j/data/mq/store/mybatis/repository/impl/MybatisInboxRecordRepositoryImpl.java)
  在消费会话创建保存点，只对重复键回退到该保存点。其他失败交回宿主回滚。
- [MybatisOutboxRecordRepositoryImpl](src/main/java/io/ddd4j/data/mq/store/mybatis/repository/impl/MybatisOutboxRecordRepositoryImpl.java)
  按到期顺序筛选候选消息，条件更新成功后才回读。重排时先锁定消息并读取次数，入口用 `MQDeliveryPolicy` 计算下次状态，同一短事务更新。
- `MybatisMQOutboxStore` 在独立事务提交前完成消息头解码。遇到坏数据时整批领取回滚，避免留下无法发送的租约。

[InboxRecordMapper.xml](src/main/resources/io/ddd4j/data/mq/store/mybatis/mapper/InboxRecordMapper.xml) 只登记去重键，
[OutboxRecordMapper.xml](src/main/resources/io/ddd4j/data/mq/store/mybatis/mapper/OutboxRecordMapper.xml) 负责待发记录和租约变更。两份
XML 的包路径和命名空间必须与接口一致。
[OutboxRecordEntityMapper](src/main/java/io/ddd4j/data/mq/store/mybatis/mapper/OutboxRecordEntityMapper.java)
在消息契约与 [OutboxRecordEntity](src/main/java/io/ddd4j/data/mq/store/mybatis/entity/OutboxRecordEntity.java) 之间转换。
去重保存点必须取自写入使用的同一会话，派发工厂只复用数据源。

在订单的非自动提交 `SqlSession` 上构造 `MybatisMQOutboxStore(session)`。`append`
通过 `MybatisOutboxRecordRepository.insertData` 调用 `OutboxRecordMapper.insertData`，由 MyBatis
跟踪变更。业务方统一 `commit()` 或 `rollback()`。业务会话不要跨线程共享。

消费端在当前消费事务中构造 `MybatisMQInboxStore(session)`。`recordIfAbsent` 返回 true 才执行业务写入，提交后再
ACK。重复的消费者与消息组合会回滚到保存点并返回 false，保留本次事务之前的其他写入。驱动须支持保存点，去重必须使用能即时返回影响行数的
SIMPLE 或 REUSE 执行器。其他异常应回滚整笔消费。

## 派发的租约

[Outbox](src/main/java/io/ddd4j/data/mq/store/mybatis/MybatisMQOutboxStore.java)
用业务环境的数据源创建独立会话工厂。数据源必须能另借连接，不能返回绑定外层业务事务的连接。领取、确认、重排、重放各自提交，Broker
等待期间不持锁。

- 候选读取与领取更新共享到期条件。租约等于当前时间时仍归旧持有者，只有严格过期后才能接管。
- 发布和失败回写检查消息标识、持有者、状态和租约。失败重排先锁定尝试次数，耗尽后进入死信，重放清空旧租约与错误。
- `msg_id` 全局唯一，租户只供审计和检索。逻辑删除的 Outbox 不再派发，已登记的 Inbox 仍防止重复消费。

## 表和验证

[MySQL 迁移](../schema/mq-store/mysql/V2026_12_02_1__create_mq_delivery_tables.sql) 在 JAR 内位于
`META-INF/ddd4j/mq-store/mysql/`，按宿主迁移流程执行一次。H2、MySQL、PostgreSQL
使用同一份[事务契约](src/test/java/io/ddd4j/data/mq/store/mybatis/MybatisMQStoreContract.java)，覆盖并发重复登记、租约接管、事务回滚及损坏消息头。
