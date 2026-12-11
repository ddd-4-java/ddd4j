# ddd4j-data-event-store-jdbi

## 一笔追加如何落到 Jdbi 的 Handle

[JdbiEventStore.ensureInitialized](src/main/java/io/ddd4j/data/event/store/jdbi/JdbiEventStore.java) 负责首次访问的准备工作，初始化成功后才能复用这个状态。[JdbiEventStore.append](src/main/java/io/ddd4j/data/event/store/jdbi/JdbiEventStore.java) 在数据库事务内查询聚合当前版本、分配位置并逐条写入。相同聚合的旧版本请求与多个聚合争用全局位置可能都发生在插入附近，只有后者等可重试错误交给 [EventStoreRetry.isRetriable](src/main/java/io/ddd4j/data/event/store/jdbi/EventStoreRetry.java)。

调用者用聚合类型、ID 和版本范围重建该聚合。消费多聚合事件时则调用 `readAll`，并用 [JdbiProjectionPositionRepository](src/main/java/io/ddd4j/data/projection/jdbi/JdbiProjectionPositionRepository.java) 保存消费进度。调整 SQL 或迁移表时，应保留这两种排序与索引的含义，不能用某个聚合最新版本作全局恢复点。

检查同一个 Handle 上的事务与位置分配。版本冲突要交回业务调用者，数据库争用按现有分类处理。改 JDBC 时间戳读写时分别设置数据库与 JVM 时区，再从数据库读回事件。在一个默认时区内自写自读容易掩盖偏移。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [JdbiEventStore](src/main/java/io/ddd4j/data/event/store/jdbi/JdbiEventStore.java) | 表初始化、按流追加、按流读取和全局读取共用存储实现。检查读写次序时保留流版本与全局位置。 |
| [EventStoreRetry](src/main/java/io/ddd4j/data/event/store/jdbi/EventStoreRetry.java) | 先按真实 SQL 异常确定是否属于可重试冲突，再检查重试后的位置分配，避免把永久错误纳入重试。 |
| [JdbiProjectionPositionRepository](src/main/java/io/ddd4j/data/projection/jdbi/JdbiProjectionPositionRepository.java) | 重启恢复从持久化的检查点开始。调整读取起点时一起核对第一条返回事件。 |

## 排查顺序

排查并发追加要记录两个事务的期望版本、提交结果及最终读取顺序。单线程读写只能覆盖基本映射。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 无关错误不会进入重试 | [EventStoreRetryClassificationParityTest](src/test/java/io/ddd4j/data/event/store/jdbi/EventStoreRetryClassificationParityTest.java) · `unrelatedFailuresAreNotRetriable` |
| MySQL 跨时区写入和读回时间戳 | [JdbiEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jdbi/JdbiEventStoreMysqlIT.java) · `timestampShouldRoundTripAcrossTimezonesOnMysql` |

## 回归

优先运行 [EventStoreRetryClassificationParityTest](src/test/java/io/ddd4j/data/event/store/jdbi/EventStoreRetryClassificationParityTest.java)、[JdbiEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jdbi/JdbiEventStoreMysqlIT.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-jdbi -am -Dtest=EventStoreRetryClassificationParityTest,JdbiEventStoreMysqlIT -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-event-store-jdbi -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker 往返。
