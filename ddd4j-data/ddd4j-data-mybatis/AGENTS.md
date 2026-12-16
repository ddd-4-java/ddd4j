# ddd4j-data-mybatis

## 业务数据对象 CRUD

JSON 列表字段可由应用直接引入 `io.github.easy4j:mybatis-enhance-typehandler`。读取空列要保留 null 时使用
`ListTypeHandler<T>`，需要可追加元素的空列表时继承 `org.apache.ibatis.enhance.typehandler.JsonListTypeHandler<T>` 并在
`elementType()` 提供 Jackson 类型引用。映射放在 Mapper 的具体列和写入参数上。通用处理器由上游维护。

业务仓储继承 [BaseRepositoryImpl](src/main/java/io/ddd4j/data/mybatis/repository/impl/BaseRepositoryImpl.java)，传入宿主绑定到
SQL 会话的 Mapper，直接调用仓储的 `insertData(row)`、`findDataById(id)`、`updateDataById(id, row)` 和 `deleteDataById(id)`
。普通 Mapper 实现 [MybatisCrudMapper](src/main/java/io/ddd4j/data/mybatis/repository/MybatisCrudMapper.java)，在 XML
或注解中映射 `deleteById` 的逻辑或物理删除 SQL。更新字段、null 绑定和条件由原生 SQL 定义。普通业务仓储可以保留空类体，由宿主把当前会话的
Mapper 交给继承的 `setBaseMapper`。普通条件查询基于 Mapper 的无参 `selectList` SQL 和 ResultMap，基础查询须能作为派生表使用。数据库分页在
MySQL、MariaDB、SQLite 使用 LIMIT/OFFSET，其他数据库使用 SQL 标准 OFFSET/FETCH，专有方言可覆盖原生 SQL。原生 Mapper 在该 SQL
中保留表名、逻辑删除与业务可见性，租户拦截器照常执行。查询字段 `configCode` 自动映射为等值条件，筛选、排序、分页和计数在数据库执行。分组、投影或跨表查询可覆盖
`selectRows` 与 `countRows` 使用业务 XML。

生产宿主通过构造器或 `setBaseMapper` 注入能随当前事务取得会话的 Mapper。无参构造只初始化元数据，绑定 Mapper
后才自动注册仓储实例。按请求打开的裸 `SqlSession` 及其 Mapper 只在该会话内有效；测试手工装配时，在独立生命周期内使用并在结束时清理
Model 和 Query 注册。

## 原生 Mapper 如何被两种存储复用

`MybatisAggregateRepository` 是约束 `EnhanceMapper<P>`、模型、行、查询和 ID 的接口。
[AbstractMybatisAggregateRepository](src/main/java/io/ddd4j/data/mybatis/repository/impl/AbstractMybatisAggregateRepository.java)
保留业务 CRUD 和映射实现。
[事件仓储](../ddd4j-data-event-store-mybatis/AGENTS.md)和[消息仓储](../ddd4j-data-mq-store-mybatis/AGENTS.md)
都从 `BaseRepositoryImpl` 取得行类型和当前 Mapper 的写入能力。追加允许会话延迟回报批处理计数，消费去重必须拿到即时行数，否则回退到保存点。
不能将消费会话当作普通全局业务 Mapper 注册。

## 把核心上下文带到原生 MyBatis

[Ddd4jMybatisConfigurer.build](src/main/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurer.java)
按配置装入租户、加密、签名、解密拦截器，最后装入 SQL
观测。租户回调在执行时从 [ThreadContext](../../ddd4j-core/src/main/java/io/ddd4j/core/context/ThreadContext.java) 读取
tenant ID，同一个工厂能服务不同请求。签名依赖已配置的加密处理器。下游持有的是组装好的 MyBatis 拦截器，租户身份仍由请求或任务的作用域提供。

[AbstractMybatisAggregateRepository.save](src/main/java/io/ddd4j/data/mybatis/repository/impl/AbstractMybatisAggregateRepository.java)
把模型转为持久化对象，填充新增审计后调用 Mapper 的 insert。更新由 `updateById` 或 `saveOrUpdate` 走更新填充。写入通过当前会话的业务
Mapper 执行。修改 Mapper
或共享配置时，订单样例的 [CatalogDatabase.open](../../ddd4j-samples/ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)
把这个配置器生成的拦截器加入 MyBatis Configuration 后才创建会话工厂。这里的仓储和 MyBatis-Plus 仓储是供不同持久化接入方式选择的实现。

沿 Configurer 安装的处理器核对最终 SQL 与字段读写。嵌套租户作用域退出时要恢复外层值并保留已有请求数据。字段写入需加密，读到无效签名时需拒绝。涉及锁定读的改动另用交易
Mapper 的真实 MySQL 联表语句验证。

## 按改动定位源码

| 源码入口                                                                                                     | 维护时关注的行为                                                        |
|--------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------|
| [Ddd4jMybatisConfigurer](src/main/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurer.java)             | 先确认调用方是否实际应用配置，再跟踪 MyBatis 拦截器、扩展或组件的注册。 |
| [Ddd4jTenantContext](src/main/java/io/ddd4j/data/mybatis/context/Ddd4jTenantContext.java)                    | 从租户作用域的建立追到关闭，尤其检查嵌套调用和复用线程的后续请求。      |
| [MybatisAggregateRepository](src/main/java/io/ddd4j/data/mybatis/repository/MybatisAggregateRepository.java) | 从聚合仓储调用追到 Mapper，核对传入的租户、标识和值映射。               |

## 业务表审计实体

按需继承 [AuditEntityBase](src/main/java/io/ddd4j/data/mybatis/entity/AuditEntityBase.java)
获得五个审计字段。带租户列的表可继承 [TenantAwareEntity](src/main/java/io/ddd4j/data/mybatis/entity/TenantAwareEntity.java)
，用已有 `@TenantId` 和租户拦截器接入当前上下文。具体实体声明主键属性，生成键由 Mapper 映射。

通过聚合仓储插入时，`@OnCreate` 补齐缺省的创建时间，更新时间默认留空。`@OnUpdate` 在更新时刷新审计时间。业务 Mapper
的更新语句负责写入 `updated_by` 和 `updated_time`，创建字段只出现在插入语句。逻辑删除由 Mapper 在目标租户范围内更新
`deleted = 1` 和更新时间，并在常规查询和更新中约束 `deleted = 0`。直接调用 Mapper 时，缺省值由 Mapper
或数据库提供。[订单表用例](src/test/java/io/ddd4j/data/mybatis/repository/NativeOrderAuditMySQLTest.java)

## 排查顺序

SQL 已执行但结果越租户时，先对照上下文和最终 SQL 的参数。仅检查应用传给仓储的租户值不足以定位过滤问题。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                                            |
|----------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 写入加密与读取时拒绝无效签名     | [Ddd4jMybatisConfigurerEncryptionTest](src/test/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurerEncryptionTest.java) · `configuredHandlerEncryptsOnWriteAndRejectsAnInvalidSignatureOnRead` |
| 嵌套作用域恢复租户并保留请求数据 | [Ddd4jTenantRequestContextContractTest](src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantRequestContextContractTest.java) · `sharesTenantAndRestoresNestedScopesWithoutClearingRequestData`   |

## 工单查询与批量补预约

`ConfigQuery extends Query<Config>` 声明 `configCode` 后，通过 `first()` 找到配置，修改聚合后调用 `update()`。技师列表在请求
`fills("appointment")` 时由仓储的 `fill(Query<Technician>, List<Technician>)` 一次收到当前页，在同一会话按预约 ID
集合查询和回填。未请求时直接返回主记录。[两条工单链路](src/test/java/io/ddd4j/data/mybatis/repository/WorkorderQueryContractTest.java)

## 回归

优先运行 [Ddd4jMybatisConfigurerEncryptionTest](src/test/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurerEncryptionTest.java)、[Ddd4jTenantRequestContextContractTest](src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantRequestContextContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-mybatis -am -Dtest=Ddd4jMybatisConfigurerEncryptionTest,Ddd4jTenantRequestContextContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-mybatis -am verify
```
