# ddd4j-data-mybatisplus

## 业务数据对象 CRUD

业务仓储继承 [BaseRepositoryImpl](src/main/java/io/ddd4j/data/mybatisplus/repository/impl/BaseRepositoryImpl.java)，传入宿主的
`BaseMapper`，直接调用仓储的 `insertData(row)`、`findDataById(id)`、`updateDataById(id, row)` 和 `deleteDataById(id)`
。使用原生元数据设置更新目标主键，字段填充、租户拦截、乐观锁和逻辑删除沿用 Mapper 配置。允许显式写入 null 的业务列用
`@TableField(updateStrategy = FieldStrategy.ALWAYS)` 声明。

生产宿主通过构造器或 `setBaseMapper` 注入能随当前事务取得会话的 Mapper。无参构造只初始化元数据，绑定 Mapper
后才自动注册仓储实例。按请求打开的裸 `SqlSession` 及其 Mapper 只在该会话内有效；测试手工装配时，在独立生命周期内使用并在结束时清理
Model 和 Query 注册。

裸 `openSession(false)` 的批写必须能被同一会话回滚。Plus 集合方法可能另开会话，三种批写入口在手动事务中沿用原 Mapper
的逐条操作。自动提交和托管会话沿用原有集合调用。修改批处理时用[独立会话读取回滚结果](src/test/java/io/ddd4j/data/mybatisplus/repository/MybatisAggregateRepositoryMySQLTest.java)
，同时核实新增记录消失和原值恢复。

## 业务 Mapper 与框架表的边界

[MybatisAggregateRepository](src/main/java/io/ddd4j/data/mybatisplus/repository/MybatisAggregateRepository.java)
声明 Plus 契约。`AbstractMybatisAggregateRepository` 保留业务 Mapper 的注册、表元数据与批处理，`BaseRepositoryImpl` 提供普通行操作及专用插入。
[事件](../ddd4j-data-event-store-mybatisplus/AGENTS.md)和[消息](../ddd4j-data-mq-store-mybatisplus/AGENTS.md)
使用 Plus 仓储，`MapperSession.current` 从业务代理取得真实会话。专用写入使用该会话的事件或消息 Mapper，不能把订单 Mapper 强转成事件 Mapper。

## 空仓储与关联回填

普通仓储通过泛型声明 Mapper、聚合、PO、Query、主键类型，可以保留空类体。宿主用 `setBaseMapper` 绑定会话 Mapper。配置查询对象声明
`configCode` 后，继承的 `first()` 将条件交给原生 QueryWrapper，返回的配置可直接 `update()`。仓储只在需要关联装配时覆盖批量
`fill`，例如 `fills("appointment").page()` 在主查询分页后按当前页技师的预约 ID 集合取数。默认 CRUD 沿用 MyBatis-Plus
的逻辑删除、租户和事务配置。[工单查询与统计用例](src/test/java/io/ddd4j/data/mybatisplus/repository/WorkorderQueryContractTest.java)

JSON 字段优先用原生 `JacksonTypeHandler`。旧表约定空列表写 SQL NULL、NULL 读作可修改空列表时，在启用 `autoResultMap` 的 PO
上为具体的 `List<T>` 字段选用 `mybatis-plus-enhance-extension` 中的
`com.baomidou.mybatisplus.enhance.typehandler.JsonListTypeHandler`。元素类型由字段泛型提供，避免全局注册或为每种报价对象编写一个处理器。

业务子类可以在 `getBaseWrapper` 收窄可见范围。计数、条件更新和删除必须保留该限制。多列投影一次传给 `select`，计数用
`COUNT(*)`。显式排序优先于 PO 默认顺序，分组 OR 整体与租户和普通条件取交集。

## SQL 执行前与结果返回后分别能做什么

[Ddd4jMybatisConfigurer.build](src/main/java/io/ddd4j/data/mybatisplus/config/Ddd4jMybatisConfigurer.java)
把核心租户上下文和数据权限接到 Plus 插件链。`dataScope` 与 `dataPermission`
提供同一个数据权限插槽，配置器拒绝同时指定。其后还安装乐观锁、整表写入保护、分页及按需启用的字段保护。需要改可见范围时，先确定应该改变权限谓词还是调用方提供的上下文。

结果集返回后，`QueryResultCallbackInterceptor`
把结果交给 [AggregateQueryResultFiller.fill](src/main/java/io/ddd4j/data/mybatisplus/repository/AggregateQueryResultFiller.java)
。它从查询结果收集聚合，查找匹配的批量填充处理器并回填。这个时机已经得到查询结果。扩展关联信息的回填应复用这条链，修改 SQL
的职责留在对应的前置拦截器。

在已有 BaseMapper 和拦截器链内维护数据访问，单表条件沿用 Lambda，复杂查询进入
XML。线程池复用时覆盖成功和异常两种退出，下一任务都应读到自己的租户。并发测试使用同一个 delegate，能捕获每次新建对象测不到的串租户问题。

实现入口见 [Ddd4jMybatisConfigurer](src/main/java/io/ddd4j/data/mybatisplus/config/Ddd4jMybatisConfigurer.java)、[Ddd4jTenantContext](src/main/java/io/ddd4j/data/mybatisplus/context/Ddd4jTenantContext.java)。

## 按改动定位源码

| 源码入口                                                                                                         | 维护时关注的行为                                                                 |
|------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| [AggregateBatchFillHandler](src/main/java/io/ddd4j/data/mybatisplus/repository/AggregateBatchFillHandler.java)   | 批量填充时沿主记录标识追到关联结果。核对空结果、重复键及一批包含多个聚合的情况。 |
| [AggregateQueryResultFiller](src/main/java/io/ddd4j/data/mybatisplus/repository/AggregateQueryResultFiller.java) | 先定位查询返回的对象形态，再检查填充逻辑是否覆盖该结果形态及其子记录。           |

## 业务表审计实体

按需继承 [AuditEntityBase](src/main/java/io/ddd4j/data/mybatisplus/entity/AuditEntityBase.java)
获得五个字段，或继承 [TenantAwareEntity](src/main/java/io/ddd4j/data/mybatisplus/entity/TenantAwareEntity.java) 一并映射
`tenant_id`。具体实体按实际表结构声明 `@TableId`。租户 SQL 仍通过现有 Configurer 装配，逻辑删除由 `@TableLogic` 交给
BaseMapper，复杂 XML 查询应显式加入删除条件。

使用新基类的会话工厂注册 [AuditMetaObjectHandler](src/main/java/io/ddd4j/data/mybatisplus/plugins/handler/AuditMetaObjectHandler.java)
。原生装配可在创建会话工厂前调用
`GlobalConfigUtils.getGlobalConfig(configuration).setMetaObjectHandler(new AuditMetaObjectHandler())`
。宿主已有处理器时，由其插入和更新回调委派审计字段，使用同一个注册位置。创建者、更新者由调用方赋值，首次插入可保留显式审计值，更新刷新时间到毫秒。
`deleteById` 沿用已有操作者字段并更新时间。新基类使用 Plus 字段填充，已有的 DDD4J
字段注解继续由仓储处理。[订单表用例](src/test/java/io/ddd4j/data/mybatisplus/repository/PlusOrderAuditMySQLTest.java)

## 排查顺序

处理数据范围问题时区分查询条件生效与查询后填充。记录原 SQL 的结果集及填充后的对象，可以缩小改动位置。

## 已有行为用例

| 要核对的行为                         | 对应用例                                                                                                                                                                                              |
|--------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 其他线程尝试关闭时保留原租户与作用域 | [Ddd4jTenantContextConcurrencyTest](src/test/java/io/ddd4j/data/mybatisplus/context/Ddd4jTenantContextConcurrencyTest.java) · `rejectsForeignThreadCloseWithoutChangingEitherTenantOrConsumingScope`  |
| 嵌套作用域恢复租户并保留请求数据     | [Ddd4jTenantRequestContextContractTest](src/test/java/io/ddd4j/data/mybatisplus/context/Ddd4jTenantRequestContextContractTest.java) · `sharesTenantAndRestoresNestedScopesWithoutClearingRequestData` |

## 回归

优先运行 [Ddd4jTenantContextConcurrencyTest](src/test/java/io/ddd4j/data/mybatisplus/context/Ddd4jTenantContextConcurrencyTest.java)、[Ddd4jTenantRequestContextContractTest](src/test/java/io/ddd4j/data/mybatisplus/context/Ddd4jTenantRequestContextContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-mybatisplus -am -Dtest=Ddd4jTenantContextConcurrencyTest,Ddd4jTenantRequestContextContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-mybatisplus -am verify
```
