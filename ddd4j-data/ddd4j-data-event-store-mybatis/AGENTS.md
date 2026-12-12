# ddd4j-data-event-store-mybatis

## 一批事件何时可见

事件与投影仓储继承基础模块的 `MybatisStore<T>`，分别绑定 `mapper/EventMapper` 和投影包的 `mapper/PositionMapper`。Mapper 注册和独立会话提交归基础模块，过期版本判断和全局位置冲突重试归事件模块。

[MybatisEventStore](src/main/java/io/ddd4j/data/event/store/mybatis/MybatisEventStore.java) 实现 Core 的 `EventStore`。普通订单 CRUD 不经过事件流。采用事件溯源时，`DefaultEventSourcingRepository` 将聚合类型、标识、待提交事件和读取时的版本交给这里。

| 构造入参 | 表与事务 | 失败处理 |
|---|---|---|
| `SqlSessionFactory` | 首次使用在独立会话执行建表语句。每次追加打开非自动提交的 SIMPLE 会话，完成整批后提交。 | 未提交会话关闭时回滚。全局位置冲突允许在新事务中重新分配，过期版本让业务重新加载聚合。 |
| `SqlSession` | 调用方提前准备事件表，传入当前业务会话。适配器不执行 DDL、不关闭会话。 | 任何追加失败都须由宿主回滚整笔业务，禁止捕获后提交部分记录。 |

工厂模式需要能独立提交的事务工厂。使用容器托管事务时选择会话模式。原生会话只在本次业务范围内使用，不能缓存到跨线程单例。

## 追加、恢复与转发

[EventMapper](src/main/java/io/ddd4j/data/event/store/mybatis/mapper/EventMapper.java) 先按 `aggregate_type + aggregate_id` 校验流版本，再从全局最大位置依次分配。联合主键保护版本，`uk_position` 仲裁跨流并发。时间按 UTC 保存，事件类型、ID、因果标识和 JSON 载荷一起写入。未知类型必须报错。

`read` 的版本范围两端都包含。`readAll` 包含起点，按位置排序。同步 Relay 由 MQ Core 提供，宿主负责发送端和检查点持久化，不能把投影视图的读取位置当作发送进度。

## 投影位置和验证

[MybatisProjectionPositionRepository](src/main/java/io/ddd4j/data/projection/mybatis/MybatisProjectionPositionRepository.java) 读写宿主已建的 `ddd4j_projection_position(stream_id, next_event_number)`。传入视图更新会话可以一起提交，普通保存不提供旧位置条件竞争。多实例必须自行协调同一流的写入。

修改时保留 [事件用例](src/test/java/io/ddd4j/data/event/store/mybatis/) 的真实并发冲突、第二条失败回滚、时区、建表失败重试和 Relay 恢复断言，以及[位置用例](src/test/java/io/ddd4j/data/projection/mybatis/)的重启读回与归零。MySQL 和 PostgreSQL 容器用例需要 Docker。
