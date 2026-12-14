# ddd4j-data-event-store-mybatis

## 一批事件何时可见

`MybatisStoredEventRepository` 继承原生 `MybatisAggregateRepository`，以 `EventMapper` 为第一个泛型。
`MybatisStoredEventRepositoryImpl` 从 `BaseRepositoryImpl` 取得当前会话的单行插入。
[StoredEventOperations](src/main/java/io/ddd4j/data/event/store/mybatis/repository/StoredEventOperations.java) 统一校验版本、分配位置、构造事件行，供两种 Mapper 仓储共用。

事件入口与投影共用技术根包。[MybatisTransactions](../ddd4j-data-mybatis/src/main/java/io/ddd4j/data/mybatis/transaction/MybatisTransactions.java) 负责 Mapper 注册与会话生命周期。
[MybatisStoredEventRepositoryImpl](src/main/java/io/ddd4j/data/event/store/mybatis/repository/impl/MybatisStoredEventRepositoryImpl.java) 实现 `MybatisStoredEventRepository`。
`insertBatch` 在同一次会话中比较版本、分配位置并依次写入 [StoredEventEntity](src/main/java/io/ddd4j/data/event/store/mybatis/entity/StoredEventEntity.java)。
读取分别经 `findList` 和 `findFromPosition`。入口决定是否允许重试，检查点仓储独立使用 `PositionMapper`。

[MybatisEventStore](src/main/java/io/ddd4j/data/event/store/mybatis/MybatisEventStore.java) 实现 Core 的 `EventStore`
。普通订单 CRUD 不经过事件流。采用事件溯源时，`DefaultEventSourcingRepository` 将聚合类型、标识、待提交事件和读取时的版本交给这里。

| 构造入参            | 表与事务                                                                               | 失败处理                                                                               |
|---------------------|----------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------|
| `SqlSessionFactory` | 首次使用在独立会话执行建表语句。每次追加打开非自动提交的 SIMPLE 会话，完成整批后提交。 | 未提交会话关闭时回滚。全局位置冲突允许在新事务中重新分配，过期版本让业务重新加载聚合。 |
| `SqlSession`        | 调用方提前准备事件表，传入当前业务会话。适配器不执行 DDL、不关闭会话。                 | 任何追加失败都须由宿主回滚整笔业务，禁止捕获后提交部分记录。                           |

工厂模式需要能独立提交的事务工厂。使用容器托管事务时选择会话模式。原生会话只在本次业务范围内使用，不能缓存到跨线程单例。

工厂模式初始化新库时按数据库产品选择[共表脚本](../schema/event-store/README.md)。MySQL 使用 `utf8mb4_bin`，确保 `Shop-A` 和
`shop-a` 各自拥有独立的流。旧表需迁移，不能依靠重复建表修正排序规则。

## 追加、恢复与转发

[EventMapper](src/main/java/io/ddd4j/data/event/store/mybatis/mapper/EventMapper.java) 先按
`tenant_id + aggregate_type + aggregate_id` 校验流版本。`aggregate_id` 取 `asTypedString()`。租户和行 ID
构成主键，流内版本由独立唯一键保护，`uk_position` 仲裁跨租户的全局位置竞争。时间按 UTC 保存，事件类型、ID、因果标识和 JSON
载荷一起写入。未知类型必须报错。

`EventStoreTenant.current()` 在操作时取当前租户。`read` 的版本范围两端都包含。`readAll` 只返回当前租户，从指定位置开始按全局位置排序。同步
Relay 由 MQ Core 提供，宿主负责发送端和检查点持久化，不能把投影视图的读取位置当作发送进度。

## 投影位置和验证

[MybatisProjectionPositionRepository](src/main/java/io/ddd4j/data/event/store/mybatis/repository/impl/MybatisProjectionPositionRepository.java)
读写宿主已建的 `ddd4j_projection_position(stream_id, next_event_number)`。传入视图更新会话可以一起提交，普通保存不提供旧位置条件竞争。多实例必须自行协调同一流的写入。

修改时保留 [事件用例](src/test/java/io/ddd4j/data/event/store/mybatis/) 的真实并发冲突、第二条失败回滚、时区、建表失败重试和
Relay 恢复断言，以及[位置用例](src/test/java/io/ddd4j/data/event/store/mybatis/)的重启读回与归零。MySQL 和 PostgreSQL
容器用例需要 Docker。
