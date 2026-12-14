# ddd4j-data-mq-store-mybatisplus

## 让存储跟随业务 Mapper

两个入口分别继承原生 Inbox 和 Outbox。Plus 基础层 `MapperSession.current` 复用业务代理的真实会话。消息表专属 SQL 只放在原生消息模块的 `mapper/`。

将业务 `BaseMapper<?>` 传给 [MybatisPlusMQOutboxStore](src/main/java/io/ddd4j/data/mq/store/mybatisplus/MybatisPlusMQOutboxStore.java) 或 [MybatisPlusMQInboxStore](src/main/java/io/ddd4j/data/mq/store/mybatisplus/MybatisPlusMQInboxStore.java)。两者经 `MapperSession.current` 取得同一会话。宿主提交或回滚业务记录、消息追加和去重登记。

Inbox 要求保存点及即时执行。派发另借连接，不能把调用 Broker 的过程放进订单事务。消息标识全局唯一，业务租户过滤不应改写消息唯一键或跨租户派发条件。

[MybatisPlusMQStoreTest](src/test/java/io/ddd4j/data/mq/store/mybatisplus/MybatisPlusMQStoreTest.java) 使用真实 Mapper 验证订单和消息共同回滚，随后重新写入、去重、死信重放和确认。

## 共享规则

持久化 SQL 与事务规则归 [MyBatis 工件](../ddd4j-data-mq-store-mybatis/AGENTS.md)。变更共享 SQL 时同时跑两个工件。Plus 层只负责定位业务会话，宿主须将框架表从面向普通业务表的租户和数据权限改写规则中区分出来。
