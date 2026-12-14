# ddd4j-data-event-store-jpa

## 追加一批事件之前先确定事务的所有者

宿主提供 `EntityManager`，事件入口和仓储使用同一事务资源。独立模式通过 [JpaAggregateRepository.executeIndependent](../ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/JpaAggregateRepository.java) 开启并结束自己的本地事务。参与模式把提交、回滚和清理交给宿主。

## 为什么继承业务仓储仍能保持事件只追加

[StoredEventEntity](src/main/java/io/ddd4j/data/event/store/jpa/entity/StoredEventEntity.java) 继承 `TenantAwareEntity`，由父类生成雪花 ID、填充审计列。[StoredEventEntityId](src/main/java/io/ddd4j/data/event/store/jpa/entity/StoredEventEntityId.java) 继承 `TenantAwareId`，用 `(tenant_id, id)` 定位事件行。流版本由租户、聚合类型、类型化聚合标识和版本的唯一约束保护。跨租户的全局位置另有唯一约束。[共表契约与旧库迁移](../schema/event-store/README.md)

```mermaid
flowchart BT
    I["JpaStoredEventRepositoryImpl"] -->|继承| E["JpaStoredEventRepository"]
    E -->|继承| B["BaseRepositoryImpl"]
    B -->|继承| A["JpaAggregateRepository"]
    S["JpaEventStore"] -->|注入| E
```

[JpaStoredEventRepository](src/main/java/io/ddd4j/data/event/store/jpa/repository/JpaStoredEventRepository.java) 固定模型、实体、查询和主键四个泛型。模型 [StoredEventRecord](src/main/java/io/ddd4j/data/event/store/jpa/model/StoredEventRecord.java) 是查询快照，业务仍通过 Core 的 `EventStore` 接口读写。构造时以 `SCOPED` 登记模型映射，禁止把事务内的仓储发布成全局实例。

1. [JpaEventStore.append](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java) 通过 `count(StoredEventQuery.stream(...))` 校验期望版本。空批次和过期版本不申请位置。
2. 校验通过后每批只调用一次 `lockLatestPosition()`。`nextPosition()` 在当前事务内看到此前写入的行，使用父类 `insertData` 追加。空表无行可锁，首写竞争交给位置唯一约束，失败后须回滚整批。
3. 两个 `read` 和 `readAll` 共用 [StoredEventQuery](src/main/java/io/ddd4j/data/event/store/jpa/query/StoredEventQuery.java) 和父类 `findList`。范围查询包含两端，全局读取按位置限量。每次操作重新取得当前租户。按主键读取检查租户，条件查询强制租户谓词，通用更新、删除及受管实体直接改写都受阻。
4. 自定义仓储可继承默认实现，或从抽象仓储实现位置锁与位置分配。要改变版本校验、查询或追加，在同一资源上覆盖对应的 `count`、`findList` 重载或 `insertData`，保留租户和只追加约束。

## 提交和失败由谁负责

构造方式决定失败后谁能回滚。默认实例管理本地事务。`participating` 要求已有活动的本地事务，[JpaEventStore.participatingManaged](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java) 则接入已加入的托管事务。订单状态和事件要随同一业务事务回滚时，装配处的选择就是契约的一部分。

对读侧，[JpaProjectionCommitter.commit](src/main/java/io/ddd4j/data/projection/jpa/JpaProjectionCommitter.java) 在同一事务里执行视图回调并有条件地推进检查点。若已有更新者抢先推进，调用方需要识别过期或冲突结果。聚合的 expectedVersion、事件的全局位置、投影的 streamId 分别回答不同问题，不可互换。

先确认 EntityManager 的事务属于调用方还是仓储。外层回滚须连同已追加事件一起撤销，位置查询不能提交调用方事务。修改持久化注解、唯一约束或方言时，在受影响数据库验证旧版本追加失败后事件行数。

两个 `read` 重载和 `readAll` 都返回只读快照。调用方需要原地排序、增删元素时，先用 `new ArrayList<>(events)` 创建自己的副本。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [JpaEventStore](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java) | 先区分存储本身管理事务和参与调用方事务的入口。改提交或异常处理时记录 EntityManager 的所有者。 |
| [JpaStoredEventRepositoryImpl](src/main/java/io/ddd4j/data/event/store/jpa/repository/impl/JpaStoredEventRepositoryImpl.java) | 只保留末行加锁与全表位置分配，锁定查询不能按租户过滤。 |
| [EntityManagerProjectionPositionRepository](src/main/java/io/ddd4j/data/projection/jpa/repository/impl/EntityManagerProjectionPositionRepository.java) | 返回独立快照。重置缺行时创建零位置，批量变更后只刷新目标行，保留其他受管对象。 |
| [JpaProjectionCommitter](src/main/java/io/ddd4j/data/projection/jpa/JpaProjectionCommitter.java) | 投影更新和检查点推进应在同一提交结果中观察。查检查点提前时保留事务回滚后的数据库状态。 |

## 排查顺序

同一次业务写入失败时，应从另一个事务重读可见状态。仅在当前 EntityManager 里读取会受到一级缓存影响。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 父类继承、复合主键及流唯一约束 | [StoredEventEntityMappingTest](src/test/java/io/ddd4j/data/event/store/jpa/StoredEventEntityMappingTest.java) |
| 通用 CRUD 不得越租户或修改历史 | [JpaEventStoreTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreTest.java) · `inheritedCrudReadsTenantKeyButCannotRewriteEventHistory` |
| EntityManager 未加入事务时拒绝托管读取 | [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java) · `managedReadMustRejectWhenEntityManagerIsNotJoinedWithoutMarkingRollback` |
| 自定义仓储接管锁与位置分配，空批次不加锁 | [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java) · `customRepositoryLocksOnceBeforeAllocatingPositionsForTheBatch` |
| PostgreSQL 上从独立连接确认业务行、事件和真实 Outbox 一起回滚或提交 | [JpaEventStorePostgresIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStorePostgresIT.java) · `realOutboxAndEventAppendShareCallerRollbackAndRetry` |
| MySQL 追加和读取保留事件类型 | [JpaEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreMysqlIT.java) · `appendAndReadShouldRoundTripTypedEventOnMysql` |

## 回归

优先运行 [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java)、[JpaEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreMysqlIT.java)。

从仓库根目录可先执行以下定向回归，再通过 Panache 的测试依赖构建全部五个事件模块并检查用例报告。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-jpa -am -Dtest=JpaManagedParticipationTest,JpaEventStoreMysqlIT,JpaEventStorePostgresIT -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl :ddd4j-data-event-store-panache -am clean verify
python3 scripts/verify-jpa-repository-reports.py
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker 往返。
