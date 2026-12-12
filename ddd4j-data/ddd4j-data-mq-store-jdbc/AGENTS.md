# JDBC 消息存储

业务方把当前事务的 `java.sql.Connection` 交给存储适配器，让业务写入与消息记录具有相同的提交结果。该工件依赖 `ddd4j-mq-core` 的同步 Outbox/Inbox 契约，可以配合原生 JDBC 或能提供事务连接的数据访问框架。宿主选择 JDBC 驱动、数据源、Broker、触发派发的时机和消费事务。

## 业务事务与派发事务

| 入口 | 连接由谁提供 | 由谁提交 |
|---|---|---|
| `JdbcMQOutboxStore.append` | `currentConnection` 每次返回写业务数据的同一连接，自动提交已关闭 | 应用提交或回滚整笔业务 |
| `JdbcMQInboxStore.recordIfAbsent` | 同一消费事务的连接，驱动须支持保存点 | 首次登记与消费业务一起提交。重复登记回到插入前的保存点，调用方仍可完成事务 |
| `claim`、`markPublished`、`reschedule`、`replay` | `dispatchDataSource` 每次借出一条独立连接，指向相同数据库 | 适配器在每次调用结束时提交或回滚并归还连接，MQ Core 在两次存储操作之间调用 Broker |

手动管理事务时，`new JdbcMQOutboxStore(dataSource, () -> connection)` 与 `new JdbcMQInboxStore(() -> connection)` 可以绑定本次调用。作为共享实例时，连接提供器应按当前业务事务取连接。若用连接池或事务代理，传给派发端的 DataSource 必须能独立借还连接。[Outbox](src/main/java/io/ddd4j/data/mq/store/jdbc/JdbcMQOutboxStore.java) · [Inbox](src/main/java/io/ddd4j/data/mq/store/jdbc/JdbcMQInboxStore.java) · [事务边界](src/main/java/io/ddd4j/data/mq/store/jdbc/JdbcStoreTransactions.java)

## 数据与恢复

Outbox 按可领取时间和消息 ID 排序，数据库条件更新决定租约归属，领取成功才增加尝试次数。记录写入失败或一批消息的头部 JSON 读取失败时应回滚该操作。确认、退避与死信处理复用 MQ Core 的策略，过期持有者不能确认新的租约。Inbox 以 `(consumer_id, message_id)` 为主键，MySQL、PostgreSQL 和 H2 的重复键可返回 `false`，其他 SQL 错误交给调用方回滚。消费成功的 ACK 在事务提交后由宿主发出。[派发协调器](../../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java)

三个存储工件使用相同表名、消息 ID 和状态。MySQL 的建表定义与 JPA 共用一个来源，JDBC JAR 中的手动部署资源位于 `META-INF/ddd4j/mq-store/mysql/`。PostgreSQL 集成用例使用带时区时间列。[MySQL 表定义](../schema/mq-store/mysql/V2026_12_02_1__create_mq_delivery_tables.sql) · [PostgreSQL 测试夹具](src/test/java/io/ddd4j/data/mq/store/jdbc/JdbcMQStorePostgresIT.java)

## 如何验证

从仓库根目录运行 `./mvnw -pl :ddd4j-data-mq-store-jdbc -am verify`。H2、MySQL 和 PostgreSQL 共享一套行为用例。后两组由 Testcontainers 启动真实数据库，分别查 Surefire 报告中的执行数和跳过数。[共用行为用例](src/test/java/io/ddd4j/data/mq/store/jdbc/JdbcMQStoreContract.java)
