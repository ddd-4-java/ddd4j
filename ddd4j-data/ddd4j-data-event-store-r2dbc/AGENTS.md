# ddd4j-data-event-store-r2dbc

## 同一存储提供两种执行模型

`R2dbcStoredEventRepository` 继承 `R2dbcAggregateRepository`。[实现](src/main/java/io/ddd4j/data/event/store/r2dbc/repository/impl/R2dbcStoredEventRepositoryImpl.java)
继承响应式 `BaseRepositoryImpl`，使用调用方的事务连接，按 `StoredEventEntity` 绑定追加参数。位置查询与事件追加必须在同一连接顺序完成，禁止在仓储中阻塞等待或自行订阅。

异步入口通过 [R2dbcStoredEventRepository](src/main/java/io/ddd4j/data/event/store/r2dbc/repository/R2dbcStoredEventRepository.java) 读写事件。追加通过 `R2dbcTransactions.executeIndependent`
管理连接。即使返回空的 `Mono<Void>` 也必须等提交完成，提交前取消要回滚。

`append`、`read` 和 `readAll` 在订阅时从 Reactor Context 取 `ContextConstants.TENANT_ID`，未提供时读取订阅线程的
`ThreadContext`。异步跨线程入口应显式使用 `contextWrite`。同一个 Publisher 在不同上下文订阅时分别绑定租户。版本按租户和流校验，位置按全表分配。
`EntityIdRegistry` 需要注册 `asTypedString()`
的类型前缀，才能把其他实现写入的事件还原为业务聚合标识。[共表与迁移](../schema/event-store/README.md)

[R2dbcAsyncEventStore.doAppend](src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcAsyncEventStore.java) 在
`Mono.usingWhen`
管理的连接上启动事务并追加事件，错误和取消均走回滚、归还连接的路径。[R2dbcEventStore.append](src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcEventStore.java)
将这一实现桥接到核心同步仓储接口，调用会等待异步操作完成。事件循环上的消费者应选择异步入口，避免在线程模型转换时改变上游调度行为。

[R2dbcProjectionCommitter.commit](src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcProjectionCommitter.java)
给视图回调传入当前事务的 `Connection`。它先读检查点，若工作已被取代便跳过回调。否则等待视图写入，再推进位置，最后提交。新的视图实现要使用传入连接并返回代表写入完成的
`Mono`，才能维持这条事务边界。

```mermaid
flowchart LR
  A["commit 打开事务"] --> B{"检查点是否已被推进"}
  B -->|是| C["跳过视图工作"]
  B -->|否| D["用当前 Connection 写视图"]
  D --> E["有条件推进检查点"]
  E --> F["提交并关闭连接"]
  C --> F
  D -->|异常或取消| G["回滚并关闭"]
  E -->|异常或取消| G
```

把异步结果订阅到结束再检查数据库。过期版本应作为错误信号交给订阅者，失败批次不留下事件。按版本范围读取要区分同一 ID
下的不同聚合类型。同步入口与原生异步入口分别保留错误传播。

[R2dbcStoredEventRepositoryImpl](src/main/java/io/ddd4j/data/event/store/r2dbc/repository/impl/R2dbcStoredEventRepositoryImpl.java) 使用入口传入的连接，按流查询版本，按全表分配位置。
入口按顺序追加 [StoredEventEntity](src/main/java/io/ddd4j/data/event/store/r2dbc/entity/StoredEventEntity.java)。空关联标识由 `R2dbcStatements.bindNullable` 按类型绑定。
读取在驱动的行回调内取出字段，随后才在入口反序列化。检查点读写独立归 [R2dbcProjectionPositionRepository](src/main/java/io/ddd4j/data/event/store/r2dbc/repository/impl/R2dbcProjectionPositionRepository.java)。

## 按改动定位源码

| 源码入口                                                                                                                                                                                                                         | 维护时关注的行为                                                               |
|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| [R2dbcAsyncEventStore](src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcAsyncEventStore.java)                                                                                                                                  | 沿发布者的订阅、追加、提交及回滚检查连接释放。取消订阅也是一个需要清理的出口。 |
| [R2dbcEventStore](src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcEventStore.java)                                                                                                                                            | 同步调用方从这个入口进入。修改异步实现时注意同步包装如何向上游传播异常。       |
| [R2dbcProjectionCommitter](src/main/java/io/ddd4j/data/event/store/r2dbc/R2dbcProjectionCommitter.java) | 视图写入和检查点推进在提交边界汇合。诊断时同时保留两个持久化结果。             |

## 排查顺序

区分创建 Publisher 与实际发起 SQL 的时刻。有关失败、取消和连接释放的问题，必须追到终止信号。

## 已有行为用例

| 要核对的行为                               | 对应用例                                                                                                                                                                   |
|--------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 第二条插入失败时整批回滚并允许用原版本重试 | [R2dbcAsyncEventStoreTest](src/test/java/io/ddd4j/data/event/store/r2dbc/R2dbcAsyncEventStoreTest.java) · `secondDatabaseInsertFailureRollsBackBatchAndAllowsVersionRetry` |
| PostgreSQL 读写保留元数据类型              | [R2dbcEventStorePostgresIT](src/test/java/io/ddd4j/data/event/store/r2dbc/R2dbcEventStorePostgresIT.java) · `appendAndReadShouldRoundTripTypedMetadataOnPostgres`          |

## 回归

优先运行 [R2dbcAsyncEventStoreTest](src/test/java/io/ddd4j/data/event/store/r2dbc/R2dbcAsyncEventStoreTest.java)、[R2dbcEventStorePostgresIT](src/test/java/io/ddd4j/data/event/store/r2dbc/R2dbcEventStorePostgresIT.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-r2dbc -am -Dtest=R2dbcAsyncEventStoreTest,R2dbcEventStorePostgresIT -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-event-store-r2dbc -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
