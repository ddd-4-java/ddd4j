# ddd4j-data-event-store-jpa

## 追加一批事件之前先确定事务的所有者

[JpaEventStore.append](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java) 检查该聚合的当前版本，将这一批领域事件序列化成记录，并分配全局位置。构造方式决定失败后谁能回滚。默认实例管理本地事务。`participating` 要求已有活动的本地事务，[JpaEventStore.participatingManaged](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java) 则接入已加入的托管事务。订单状态和事件要随同一业务事务回滚时，装配处的选择就是契约的一部分。

对读侧，[JpaProjectionCommitter.commit](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/projection/jpa/JpaProjectionCommitter.java) 在同一事务里执行视图回调并有条件地推进检查点。若已有更新者抢先推进，调用方需要识别过期或冲突结果。聚合的 expectedVersion、事件的全局位置、投影的 streamId 分别回答不同问题，不可互换。

先确认 EntityManager 的事务属于调用方还是仓储。外层回滚须连同已追加事件一起撤销，位置查询不能提交调用方事务。修改持久化注解、唯一约束或方言时，在受影响数据库验证旧版本追加失败后事件行数。

两个 `read` 重载和 `readAll` 都返回只读快照。调用方需要原地排序、增删元素时，先用 `new ArrayList<>(events)` 创建自己的副本。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [JpaEventStore](src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java) | 先区分存储本身管理事务和参与调用方事务的入口。改提交或异常处理时记录 EntityManager 的所有者。 |
| [JpaStoredEventRepositoryImpl](src/main/java/io/ddd4j/data/event/store/jpa/JpaStoredEventRepositoryImpl.java) | 从位置分配追到新记录的持久化，分清单个聚合的版本与所有聚合共享的读取顺序。 |
| [JpaProjectionCommitter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/projection/jpa/JpaProjectionCommitter.java) | 投影更新和检查点推进应在同一提交结果中观察。查检查点提前时保留事务回滚后的数据库状态。 |

## 排查顺序

同一次业务写入失败时，应从另一个事务重读可见状态。仅在当前 EntityManager 里读取会受到一级缓存影响。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| EntityManager 未加入事务时拒绝托管读取 | [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java) · `managedReadMustRejectWhenEntityManagerIsNotJoinedWithoutMarkingRollback` |
| MySQL 追加和读取保留事件类型 | [JpaEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreMysqlIT.java) · `appendAndReadShouldRoundTripTypedEventOnMysql` |

## 回归

优先运行 [JpaManagedParticipationTest](src/test/java/io/ddd4j/data/event/store/jpa/JpaManagedParticipationTest.java)、[JpaEventStoreMysqlIT](src/test/java/io/ddd4j/data/event/store/jpa/JpaEventStoreMysqlIT.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-jpa -am -Dtest=JpaManagedParticipationTest,JpaEventStoreMysqlIT -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-event-store-jpa -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker 往返。
