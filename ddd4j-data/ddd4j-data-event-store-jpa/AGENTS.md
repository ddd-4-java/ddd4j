# ddd4j-data-event-store-jpa

## 事件与投影的入口

生产代码与测试都从 `io.ddd4j.data.event.store.jpa` 开始，按职责放在同一棵目录下。

| 位置              | 事件写入与读取                                  | 投影进度                                                                                                                              |
|-------------------|-------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------|
| 根包              | `JpaEventStore` 追加和读取事件                  | `JpaProjectionCommitter` 在调用方事务内提交视图与检查点                                                                               |
| `entity`          | `StoredEventEntity`、`StoredEventEntityId`      | [ProjectionPositionEntity](src/main/java/io/ddd4j/data/event/store/jpa/entity/ProjectionPositionEntity.java) 以流标识记录下一读取位置 |
| `repository.impl` | `JpaStoredEventRepositoryImpl` 实现事件仓储接口 | `EntityManagerProjectionPositionRepository` 实现 Core 检查点契约                                                                      |

两个实体共用包，仍分别映射事件表和检查点表。只维护投影的宿主应明确注册检查点实体。
[Spring 测试配置](../../ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/repository/jpa/TestApp.java)
演示了如何限制实体扫描。两者都用时可直接扫描 `entity` 包。

## 追加一批事件之前先确定事务的所有者

宿主提供 `EntityManager`，事件入口和仓储使用同一事务资源。独立模式通过
[JpaAggregateRepository.executeIndependent](../ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/JpaAggregateRepository.java)
开启并结束自己的本地事务。参与模式把提交、回滚和清理交给宿主。

## 事件仓储接口与默认实现

```mermaid
classDiagram
    class JpaAggregateRepository {
        <<interface>>
    }
    class JpaStoredEventRepository {
        <<interface>>
        +lockLatestPosition()
        +nextPosition() long
    }
    JpaAggregateRepository <|-- JpaStoredEventRepository
    JpaAggregateRepository <|.. AbstractJpaAggregateRepository
    AbstractJpaAggregateRepository <|-- BaseRepositoryImpl
    BaseRepositoryImpl <|-- JpaStoredEventRepositoryImpl
    JpaStoredEventRepository <|.. JpaStoredEventRepositoryImpl
    JpaEventStore --> JpaStoredEventRepository : 委托事件读写
```

[JpaStoredEventRepository](src/main/java/io/ddd4j/data/event/store/jpa/repository/JpaStoredEventRepository.java)
直接继承 `JpaAggregateRepository<StoredEventRecord, StoredEventEntity, StoredEventQuery, StoredEventEntityId>`，
只增加全表末行锁和全局位置分配两个操作。`count`、`findList`、`findDataById`、`insertData` 沿用父接口，
业务方仍通过 Core 的 `EventStore` 读写事件。

[JpaStoredEventRepositoryImpl](src/main/java/io/ddd4j/data/event/store/jpa/repository/impl/JpaStoredEventRepositoryImpl.java)
直接继承相同类型实参的 [BaseRepositoryImpl](../ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/impl/BaseRepositoryImpl.java)
并实现 `JpaStoredEventRepository`。构造时以 `SCOPED` 登记模型映射，避免把事务内的仓储发布成全局实例。
[StoredEventRecord](src/main/java/io/ddd4j/data/event/store/jpa/model/StoredEventRecord.java) 表示查询快照。
[StoredEventEntity](src/main/java/io/ddd4j/data/event/store/jpa/entity/StoredEventEntity.java) 继承
`TenantAwareEntity`，复用雪花 ID
与审计字段。[StoredEventEntityId](src/main/java/io/ddd4j/data/event/store/jpa/entity/StoredEventEntityId.java)
继承 `TenantAwareId`，以 `(tenant_id, id)` 定位事件行。流版本在同一租户、聚合类型和类型化聚合标识内唯一，
全局位置在整张表内唯一。参见[共表契约与旧库迁移](../schema/event-store/README.md)。

## 查询、追加和历史保护

1. [JpaEventStore.append](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java) 通过
   `count(StoredEventQuery.stream(...))` 校验期望版本。空批次和过期版本不申请位置。
2. 校验通过后每批只调用一次 `lockLatestPosition()`。`nextPosition()` 在当前事务内看到此前写入的行，使用父类 `insertData`
   追加。空表无行可锁，首写竞争交给位置唯一约束，失败后须回滚整批。
3. 两个 `read` 和 `readAll`
   共用 [StoredEventQuery](src/main/java/io/ddd4j/data/event/store/jpa/query/StoredEventQuery.java) 和父类 `findList`
   。范围查询包含两端，全局读取按位置限量。每次操作重新取得当前租户。按主键读取检查租户，条件查询强制租户谓词，通用更新、删除及受管实体直接改写都受阻。
4. 只定制位置策略时继承默认实现。自定义仓储也可直接实现 `JpaStoredEventRepository`，通过
   `JpaEventStore` 的仓储参数注入。独立实现必须保证按租户过滤、拒绝改写历史，并让锁、版本校验与追加共用同一事务。

## 提交和失败由谁负责

构造方式决定失败后谁能回滚。默认实例管理本地事务。`participating`
要求已有活动的本地事务，[JpaEventStore.participatingManaged](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java)
则接入已加入的托管事务。订单状态和事件要随同一业务事务回滚时，装配处的选择就是契约的一部分。

对读侧，[JpaProjectionCommitter.commit](src/main/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitter.java)
在同一事务里执行视图回调并有条件地推进检查点。若已有更新者抢先推进，调用方需要识别过期或冲突结果。聚合的
expectedVersion、事件的全局位置、投影的 streamId 分别回答不同问题，不可互换。

先确认 EntityManager 的事务属于调用方还是仓储。外层回滚须连同已追加事件一起撤销，位置查询不能提交调用方事务。修改持久化注解、唯一约束或方言时，在受影响数据库验证旧版本追加失败后事件行数。

两个 `read` 重载和 `readAll` 都返回只读快照。调用方需要原地排序、增删元素时，先用 `new ArrayList<>(events)` 创建自己的副本。

## 按改动定位源码

| 源码入口                                                                                                                                                | 维护时关注的行为                                                                              |
|---------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------|
| [JpaEventStore](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java)                                                                         | 先区分存储本身管理事务和参与调用方事务的入口。改提交或异常处理时记录 EntityManager 的所有者。 |
| [JpaStoredEventRepositoryImpl](src/main/java/io/ddd4j/data/event/store/jpa/repository/impl/JpaStoredEventRepositoryImpl.java)                           | 追加和查询复用父类能力，通用更新和删除被拒绝。位置锁与分配覆盖全表。                          |
| [EntityManagerProjectionPositionRepository](src/main/java/io/ddd4j/data/event/store/jpa/repository/impl/EntityManagerProjectionPositionRepository.java) | 返回独立快照。重置缺行时创建零位置，批量变更后只刷新目标行，保留其他受管对象。                |
| [JpaProjectionCommitter](src/main/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitter.java)                                                       | 投影更新和检查点推进应在同一提交结果中观察。查检查点提前时保留事务回滚后的数据库状态。        |

## 排查顺序

同一次业务写入失败时，应从另一个事务重读可见状态。仅在当前 EntityManager 里读取会受到一级缓存影响。

## 已有行为用例

| 要核对的行为                                                        | 对应用例                                                                                                                                                                                |
|---------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 父类继承、复合主键及流唯一约束                                      | [StoredEventEntityMappingTest](src/test/java/io/ddd4j/data/event/store/jpa/StoredEventEntityMappingTest.java)                                                                           |
| 通用 CRUD 不得越租户或修改历史                                      | [JpaEventStoreTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreTest.java) · `inheritedCrudReadsTenantKeyButCannotRewriteEventHistory`                                     |
| EntityManager 未加入事务时拒绝托管读取                              | [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java) · `managedReadMustRejectWhenEntityManagerIsNotJoinedWithoutMarkingRollback` |
| 自定义仓储接管锁与位置分配，空批次不加锁                            | [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java) · `customRepositoryLocksOnceBeforeAllocatingPositionsForTheBatch`           |
| PostgreSQL 上从独立连接确认业务行、事件和真实 Outbox 一起回滚或提交 | [JpaEventStorePostgresIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStorePostgresIT.java) · `realOutboxAndEventAppendShareCallerRollbackAndRetry`                             |
| MySQL 追加和读取保留事件类型                                        | [JpaEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreMysqlIT.java) · `appendAndReadShouldRoundTripTypedEventOnMysql`                                         |
| 检查点独立快照、重置和事务内刷新                                    | [EntityManagerProjectionPositionRepositoryTest](src/test/java/io/ddd4j/data/event/store/jpa/EntityManagerProjectionPositionRepositoryTest.java)                                         |
| 过期批次跳过视图，提交竞争时视图回滚                                | [JpaProjectionCommitterPostgresIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitterPostgresIT.java)                                                                   |
| 事件与投影代码的依赖方向                                            | [ProjectionJpaModuleIndependenceTest](src/test/java/io/ddd4j/data/event/store/jpa/arch/ProjectionJpaModuleIndependenceTest.java)                                                        |

## 回归

优先运行 [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java)、[JpaEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreMysqlIT.java)。

从仓库根目录可先执行以下定向回归，再通过 Panache 的测试依赖构建全部五个事件模块并检查用例报告。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-jpa -am -Dtest=JpaManagedParticipationTest,JpaEventStoreMysqlIT,JpaEventStorePostgresIT,EntityManagerProjectionPositionRepositoryTest,JpaProjectionCommitterTest,JpaProjectionCommitterPostgresIT,ProjectionJpaModuleIndependenceTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl :ddd4j-data-event-store-panache -am clean verify
python3 scripts/verify-jpa-repository-reports.py
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
