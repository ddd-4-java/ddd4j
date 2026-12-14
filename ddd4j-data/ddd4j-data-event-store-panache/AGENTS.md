# ddd4j-data-event-store-panache

## 独立 JTA、资源本地事务与参与宿主事务

`PanacheStoredEventRepository` 继承
`PanacheAggregateRepository`。[实现](src/main/java/io/ddd4j/data/event/store/panache/repository/impl/PanacheStoredEventRepositoryImpl.java)
继承 Panache 的 `BaseRepositoryImpl`，使用 `StoredEventQuery` 绑定流条件，校验待写行租户后调用父类插入。
普通 `TenantAwareEntity` 已把租户映射成非主键列，Hibernate 不允许子类将其重新声明为主键。事件实体继承 `AuditEntityBase`
，在自身声明两个 `@Id`，保持五套实现的表结构一致。

Quarkus 容器内用 `PanacheEventStore.managed(entityManager)`。每次追加尝试由 Panache 基础层的
`PanacheTransactions.requiringNew` 开启独立 JTA
事务，外层回滚不会撤销已提交事件。见 [独立事务用例](src/test/java/io/ddd4j/data/event/store/panache/PanacheManagedEventStoreTest.java)。
`PanacheStoredEventEntity` 保留原生公有字段，继承本框架的审计基类。`PanacheStoredEventId` 继承 `TenantAwareId`。事件行按租户和雪花
ID 定位，同一租户内按聚合类型、类型化标识和版本保护追加。

JPQL
对计数、按流读取和全局分页都显式限制当前租户。只有分配下一位置时读取全表最大值。[五种适配器共表用例](src/test/java/io/ddd4j/data/event/store/panache/SharedEventTableTest.java)
以同一个 H2 数据库校验顺序续写、版本冲突、区间查询、重放和切换租户。MyBatis-Plus 和 R2DBC
在本模块仅作为跨实现验证的测试依赖。[共表与迁移](../schema/event-store/README.md)

使用普通构造器的 [PanacheEventStore.append](src/main/java/io/ddd4j/data/event/store/panache/PanacheEventStore.java)
要求传入的 `EntityManager`
当前没有活跃的本地事务。它自行开启事务、核对聚合版本、写入整批记录并提交。写入失败则回滚。[EventStoreRetry.isRetriable](src/main/java/io/ddd4j/data/event/store/panache/EventStoreRetry.java)
决定数据库失败能否重试。调用方持有过期的聚合版本时，需要重新决定业务写入，原样重放不能消除版本差异。

业务要求事件与外层托管事务一起回滚时，可以沿 [JpaManagedParticipationIT](src/test/java/io/ddd4j/data/event/store/panache/JpaManagedParticipationIT.java)
追到相邻模块的 [JpaEventStore.participatingManaged](../ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java)
。本模块的 [QuarkusProjectionPositionRepository](src/main/java/io/ddd4j/data/event/store/panache/repository/impl/QuarkusProjectionPositionRepository.java)
保存读侧流的位置，不能据此推导业务事务已经覆盖事件写入。

[StoredEventQuery](src/main/java/io/ddd4j/data/event/store/panache/query/StoredEventQuery.java)
把当前租户、聚合类型和类型化标识绑定为一次流查询。
[PanacheStoredEventRepositoryImpl](src/main/java/io/ddd4j/data/event/store/panache/repository/impl/PanacheStoredEventRepositoryImpl.java)
负责版本计数、位置分配、写入与读取。
检查点实体 [PanacheProjectionPositionEntity](src/main/java/io/ddd4j/data/event/store/panache/entity/PanacheProjectionPositionEntity.java)
与事件实体同包。限定持久化单元时注意两种实体都会被包扫描选中。
位置仓储的 CDI 作用域与启用条件仍由 `QuarkusProjectionPositionRepository` 决定。

## 按改动定位源码

| 源码入口                                                                                                                                        | 维护时关注的行为                                                                         |
|-------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [PanacheEventStore](src/main/java/io/ddd4j/data/event/store/panache/PanacheEventStore.java)                                                     | 从 Panache 的追加与读取入口追到 Quarkus 事务。检查并发追加时分别记录聚合版本和全局位置。 |
| [EventStoreRetry](src/main/java/io/ddd4j/data/event/store/panache/EventStoreRetry.java)                                                         | 写冲突的重试要跟随数据库异常分类。重试成功也要对照最终持久化条数。                       |
| [QuarkusProjectionPositionRepository](src/main/java/io/ddd4j/data/event/store/panache/repository/impl/QuarkusProjectionPositionRepository.java) | 持久检查点的读取和保存决定应用重启后从哪里恢复。修改游标时同时检查第一批重放。           |

## 排查顺序

Quarkus 容器装配和数据库可见性应在相应集成路径核实。只调用实体方法不能覆盖真实事务提交。

## 已有行为用例

| 要核对的行为                                 | 对应用例                                                                                                                                                      |
|----------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 追加成功不触发重试等待                       | [PanacheEventStoreRetryTest](src/test/java/io/ddd4j/data/event/store/panache/PanacheEventStoreRetryTest.java) · `append_成功路径_不触发Sleeper`               |
| 相邻 JPA 实现在 Quarkus 托管事务中随外层回滚 | [JpaManagedParticipationIT](src/test/java/io/ddd4j/data/event/store/panache/JpaManagedParticipationIT.java) · `managedParticipationShouldFollowOuterRollback` |

## 回归

优先运行 [PanacheEventStoreRetryTest](src/test/java/io/ddd4j/data/event/store/panache/PanacheEventStoreRetryTest.java)、[JpaManagedParticipationIT](src/test/java/io/ddd4j/data/event/store/panache/JpaManagedParticipationIT.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-panache -am -Dtest=PanacheManagedEventStoreTest,PanacheEventStoreRetryTest,JpaManagedParticipationIT -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-event-store-panache -am verify
```
