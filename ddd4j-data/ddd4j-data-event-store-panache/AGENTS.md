# ddd4j-data-event-store-panache

## Quarkus 下，两条实际不同的写入路径

[PanacheEventStore.append](src/main/java/io/ddd4j/data/event/store/panache/PanacheEventStore.java) 要求传入的 `EntityManager` 当前没有活跃的本地事务。它自行开启事务、核对聚合版本、写入整批记录并提交。写入失败则回滚。[EventStoreRetry.isRetriable](src/main/java/io/ddd4j/data/event/store/panache/EventStoreRetry.java) 决定数据库失败能否重试。调用方持有过期的聚合版本时，需要重新决定业务写入，原样重放不能消除版本差异。

业务要求事件与外层托管事务一起回滚时，可以沿 [JpaManagedParticipationIT](src/test/java/io/ddd4j/data/event/store/panache/JpaManagedParticipationIT.java) 追到相邻模块的 [JpaEventStore.participatingManaged](../ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java)。本模块的 [QuarkusProjectionPositionRepository](src/main/java/io/ddd4j/data/projection/panache/QuarkusProjectionPositionRepository.java) 保存读侧流的位置，不能据此推导业务事务已经覆盖事件写入。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [PanacheEventStore](src/main/java/io/ddd4j/data/event/store/panache/PanacheEventStore.java) | 从 Panache 的追加与读取入口追到 Quarkus 事务。检查并发追加时分别记录聚合版本和全局位置。 |
| [EventStoreRetry](src/main/java/io/ddd4j/data/event/store/panache/EventStoreRetry.java) | 写冲突的重试要跟随数据库异常分类。重试成功也要对照最终持久化条数。 |
| [QuarkusProjectionPositionRepository](src/main/java/io/ddd4j/data/projection/panache/QuarkusProjectionPositionRepository.java) | 持久检查点的读取和保存决定应用重启后从哪里恢复。修改游标时同时检查第一批重放。 |

## 排查顺序

Quarkus 容器装配和数据库可见性应在相应集成路径核实。只调用实体方法不能覆盖真实事务提交。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 追加成功不触发重试等待 | [PanacheEventStoreRetryTest](src/test/java/io/ddd4j/data/event/store/panache/PanacheEventStoreRetryTest.java) · `append_成功路径_不触发Sleeper` |
| 相邻 JPA 实现在 Quarkus 托管事务中随外层回滚 | [JpaManagedParticipationIT](src/test/java/io/ddd4j/data/event/store/panache/JpaManagedParticipationIT.java) · `managedParticipationShouldFollowOuterRollback` |

## 回归

优先运行 [PanacheEventStoreRetryTest](src/test/java/io/ddd4j/data/event/store/panache/PanacheEventStoreRetryTest.java)、[JpaManagedParticipationIT](src/test/java/io/ddd4j/data/event/store/panache/JpaManagedParticipationIT.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-panache -am -Dtest=PanacheEventStoreRetryTest,JpaManagedParticipationIT -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-event-store-panache -am verify
```
