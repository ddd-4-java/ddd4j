# ddd4j-data-mybatis

## 把核心上下文带到原生 MyBatis

[Ddd4jMybatisConfigurer.build](src/main/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurer.java) 按配置装入租户、加密、签名、解密拦截器，最后装入 SQL 观测。租户回调在执行时从 [ThreadContext](../../ddd4j-core/src/main/java/io/ddd4j/core/context/ThreadContext.java) 读取 tenant ID，同一个工厂能服务不同请求。签名依赖已配置的加密处理器。下游持有的是组装好的 MyBatis 拦截器，租户身份仍由请求或任务的作用域提供。

[MybatisAggregateRepository.save](src/main/java/io/ddd4j/data/mybatis/repository/MybatisAggregateRepository.java) 在模型与持久化对象之间转换，并在插入、更新路径调用相应填充逻辑。执行 SQL 的细节交给仓储子类。修改 Mapper 或共享配置时，订单样例的 [CatalogDatabase.open](../../ddd4j-samples/ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java) 把这个配置器生成的拦截器加入 MyBatis Configuration 后才创建会话工厂。这里的仓储和 MyBatis-Plus 仓储是供不同持久化接入方式选择的实现。

沿 Configurer 安装的处理器核对最终 SQL 与字段读写。嵌套租户作用域退出时要恢复外层值并保留已有请求数据。字段写入需加密，读到无效签名时需拒绝。涉及锁定读的改动另用交易 Mapper 的真实 MySQL 联表语句验证。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [Ddd4jMybatisConfigurer](src/main/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurer.java) | 先确认调用方是否实际应用配置，再跟踪 MyBatis 拦截器、扩展或组件的注册。 |
| [Ddd4jTenantContext](src/main/java/io/ddd4j/data/mybatis/context/Ddd4jTenantContext.java) | 从租户作用域的建立追到关闭，尤其检查嵌套调用和复用线程的后续请求。 |
| [MybatisAggregateRepository](src/main/java/io/ddd4j/data/mybatis/repository/MybatisAggregateRepository.java) | 从聚合仓储调用追到 Mapper，核对传入的租户、标识和值映射。 |

## 业务表审计实体

按需继承 [AuditEntityBase](src/main/java/io/ddd4j/data/mybatis/entity/AuditEntityBase.java) 获得五个审计字段。带租户列的表可继承 [TenantAwareEntity](src/main/java/io/ddd4j/data/mybatis/entity/TenantAwareEntity.java)，用已有 `@TenantId` 和租户拦截器接入当前上下文。具体实体声明主键属性，生成键由 Mapper 映射。

通过聚合仓储插入时，`@OnCreate` 补齐缺省的创建时间，更新时间默认留空。`@OnUpdate` 在更新时刷新审计时间。业务 Mapper 的更新语句负责写入 `updated_by` 和 `updated_time`，创建字段只出现在插入语句。逻辑删除由 Mapper 在目标租户范围内更新 `deleted = 1` 和更新时间，并在常规查询和更新中约束 `deleted = 0`。直接调用 Mapper 时，缺省值由 Mapper 或数据库提供。[订单表用例](src/test/java/io/ddd4j/data/mybatis/repository/NativeOrderAuditMySQLTest.java)

## 排查顺序

SQL 已执行但结果越租户时，先对照上下文和最终 SQL 的参数。仅检查应用传给仓储的租户值不足以定位过滤问题。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 写入加密与读取时拒绝无效签名 | [Ddd4jMybatisConfigurerEncryptionTest](src/test/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurerEncryptionTest.java) · `configuredHandlerEncryptsOnWriteAndRejectsAnInvalidSignatureOnRead` |
| 嵌套作用域恢复租户并保留请求数据 | [Ddd4jTenantRequestContextContractTest](src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantRequestContextContractTest.java) · `sharesTenantAndRestoresNestedScopesWithoutClearingRequestData` |

## 回归

优先运行 [Ddd4jMybatisConfigurerEncryptionTest](src/test/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurerEncryptionTest.java)、[Ddd4jTenantRequestContextContractTest](src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantRequestContextContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-mybatis -am -Dtest=Ddd4jMybatisConfigurerEncryptionTest,Ddd4jTenantRequestContextContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-mybatis -am verify
```
