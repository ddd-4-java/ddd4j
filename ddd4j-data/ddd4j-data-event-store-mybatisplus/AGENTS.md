# ddd4j-data-event-store-mybatisplus

## 让存储跟随业务 Mapper

事件和检查点分别继承原生存储与原生检查点仓储。Plus 基础模块的 `MapperSession.current` 同时服务业务仓储和这两个适配器。修改代理解析时验证业务写入、事件和位置能在同一事务中回滚。

[MybatisPlusEventStore](src/main/java/io/ddd4j/data/event/store/mybatisplus/MybatisPlusEventStore.java) 和 [MybatisPlusProjectionPositionRepository](src/main/java/io/ddd4j/data/projection/mybatisplus/MybatisPlusProjectionPositionRepository.java) 都接收业务 `BaseMapper<?>`。通过 `MapperSession.current(mapper)` 取得订单写入所用的会话。把事件和检查点写入同一事务时，回滚后订单、事件和位置都不可见。

独立读写传入 `SqlSessionFactory`，事件流支持首次初始化。业务 Mapper 模式需要预建事件表，检查点表由宿主准备。失败时宿主须回滚，不能在同一笔失败事务中重试。处理过期版本时重新加载聚合。

[MybatisPlusEventStoreTest](src/test/java/io/ddd4j/data/event/store/mybatisplus/MybatisPlusEventStoreTest.java) 使用真实 Mapper、独立读取会话和 H2，检查未提交隔离、回滚、提交后重读、版本区间及过期追加。

## 共享规则

持久化 SQL 与事务规则归 [MyBatis 工件](../ddd4j-data-event-store-mybatis/AGENTS.md)。变更共享 SQL 时同时跑两个工件。Plus 层只负责定位业务会话，宿主须将框架表从面向普通业务表的租户和数据权限改写规则中区分出来。
