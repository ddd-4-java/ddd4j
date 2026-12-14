# ddd4j-data-mq-store-mybatisplus

## 让存储跟随业务 Mapper

`MybatisPlusInboxRecordRepository` 和 `MybatisPlusOutboxRecordRepository` 都继承 Plus 的 `MybatisAggregateRepository`。
[去重仓储](src/main/java/io/ddd4j/data/mq/store/mybatisplus/repository/impl/MybatisPlusInboxRecordRepositoryImpl.java)
和[待发仓储](src/main/java/io/ddd4j/data/mq/store/mybatisplus/repository/impl/MybatisPlusOutboxRecordRepositoryImpl.java)
都继承 Plus 的 `BaseRepositoryImpl`。派发回调按短事务创建新仓储，不能把业务事务中的 Mapper 带到后台。

两个入口分别继承原生 Inbox 和 Outbox。Plus 基础层 `MapperSession.current` 复用业务代理的真实会话。消息表专属 SQL
只放在原生消息模块的 `mapper/`。

将业务 `BaseMapper<?>`
传给 [MybatisPlusMQOutboxStore](src/main/java/io/ddd4j/data/mq/store/mybatisplus/MybatisPlusMQOutboxStore.java)
或 [MybatisPlusMQInboxStore](src/main/java/io/ddd4j/data/mq/store/mybatisplus/MybatisPlusMQInboxStore.java)。两者经
`MapperSession.current` 取得同一会话。宿主提交或回滚业务记录、消息追加和去重登记。

Inbox 要求保存点及即时执行。派发另借连接，不能把调用 Broker 的过程放进订单事务。消息标识全局唯一，业务租户过滤不应改写消息唯一键或跨租户派发条件。

[MybatisPlusMQStoreTest](src/test/java/io/ddd4j/data/mq/store/mybatisplus/MybatisPlusMQStoreTest.java) 使用真实 Mapper
验证订单和消息共同回滚，随后重新写入、去重、死信重放和确认。

排查领取失败时，先确认 `MapperSession.current`
指向业务会话，再查 [OutboxRecordMapper](../ddd4j-data-mq-store-mybatis/src/main/java/io/ddd4j/data/mq/store/mybatis/mapper/OutboxRecordMapper.java)
的领取条件。
`expiredLeaseCannotOverwriteNewOwner` 覆盖后继派发器接管、消息头保留以及过期持有者不能确认或重排消息。

## 共享规则

持久化 SQL 与事务规则归 [MyBatis 工件](../ddd4j-data-mq-store-mybatis/AGENTS.md)。变更共享 SQL 时同时跑两个工件。Plus
层负责定位业务会话并选择 Plus 仓储，宿主须将框架表从面向普通业务表的租户和数据权限改写规则中区分出来。
