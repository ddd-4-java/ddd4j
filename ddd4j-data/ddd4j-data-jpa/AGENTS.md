# ddd4j-data-jpa

## 业务仓储继承入口

本模块集中维护 [Criteria 查询与统计](src/main/java/io/ddd4j/data/jpa/repository/internal/JpaCriteriaQueries.java)
和[条件更新](src/main/java/io/ddd4j/data/jpa/repository/internal/JpaConditionalUpdate.java)。Panache
复用这两处实现。变更筛选、锁定或受管字段时，同时验证两套订单仓储。

普通单表仓储可以是空类。泛型依次声明聚合、PO、默认查询和主键，宿主在当前事务中绑定仓储实例。使用 `bind` 时，实体提供
`tenantId` 和 `deleted` 两个 JPA 属性，或用 `@Column` 将其他属性映射到 `tenant_id` 和 `deleted`
。仓储以当前租户及活动标记过滤查、改、删，新增由宿主租户决定归属。显式传入实体管理器和两种类型的既有构造入口继续沿用业务实体自己的删除与可见性策略。

```java
final class Configs extends BaseRepositoryImpl<Config, ConfigPO, ConfigQuery, Long> {}
final class ConfigQuery extends Query<Config> {
    String configCode;
}

var configs = BaseRepositoryImpl.bind(Configs.class, entityManager, tenantId);
var query = new ConfigQuery();
query.configCode = "dispatch";
Config saved = configs.withRepository(() -> {
    Config config = query.first();
    config.changeDispatchMode(mode);
    return config.update();
});
```

`withRepository` 只在同步回调期间将领域对象与 Query 路由到这份仓储，事务仍归宿主。直接使用仓储时，可调用
`configs.findFirst(query)` 或 `configs.page(query)`。分页的记录与总数使用相同租户、可见性和查询条件。只有请求了
`fills("appointment")` 且结果非空时，才调用仓储的 `fill(Query<T>, List<T>)`。技师仓储在此收集当前页预约 ID，一次查回需要的预约，再按
ID 写入模型。

数据对象可直接调用 `findDataById`、`insertData`、`updateDataById` 和 `deleteDataById`。更新使用 `updateDataById(id, row)`
，由显式主键定位受管实体，再写入可更新的基本属性。主键、版本、创建审计及配置为不可更新的字段保留原值。嵌入对象或关系需要同步时，业务仓储可覆盖
`applyDataUpdate`
。数据对象写入需要调用方已有事务，主键、过滤及删除行为沿用实体映射和业务仓储配置。[订单 CRUD 验证](src/test/java/io/ddd4j/data/jpa/JpaOrderAuditMySQLTest.java)

## 仓储交给领域层的对象

[AbstractJpaAggregateRepository.save](src/main/java/io/ddd4j/data/jpa/repository/impl/AbstractJpaAggregateRepository.java)
先把聚合映射为持久化对象，交给 `EntityManager.persist`
，再把带有生成主键的实体转回模型。因此持久化生成的值应沿返回路径带回调用者。查询条件也要经由仓储将领域属性转换成持久化属性。映射、条件和作用域属于适配器，聚合本身决定业务状态是否允许改变。

字段保护走另一条入口。[JpaEncryptFieldListener.prePersist](src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java)
和 `preUpdate`
在写入前处理标记字段，[JpaEncryptFieldListener.postLoad](src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java)
在加载后交给 [Ddd4jFieldCryptoHandler](../ddd4j-data-crypto/src/main/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandler.java)
。默认装配找不到 `CryptoStrategy` 会跳过处理。排查库中值与模型不一致时，要把监听器是否启用和仓储映射分别查清。

聚合属性名和 JPA 持久化属性名可以不同。改条件翻译时分别以两种属性范围查询。改字段监听时用继承来的加密字段验证写入与恢复，并覆盖空值。两类问题要在各自的映射层解决。

## 按改动定位源码

| 源码入口                                                                                                              | 维护时关注的行为                                                                                                                       |
|-----------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------|
| [JpaAggregateRepository](src/main/java/io/ddd4j/data/jpa/repository/JpaAggregateRepository.java)                      | 接口继承 Core 的 `AggregateCrudRepository` 和 `DomainObjectMapper`，增加限量查询和实体行操作。事务校验与独立事务沿用接口上的静态方法。 |
| [AbstractJpaAggregateRepository](src/main/java/io/ddd4j/data/jpa/repository/impl/AbstractJpaAggregateRepository.java) | 承接原有的领域模型注册、聚合 CRUD、Criteria 查询和属性映射。                                                                           |
| [BaseRepositoryImpl](src/main/java/io/ddd4j/data/jpa/repository/impl/BaseRepositoryImpl.java)                         | 继承通用聚合实现并提供行读写及租户绑定。业务仓储和 JPA 事件仓储实现都从这里继承。                                                      |
| [TenantAwareId](src/main/java/io/ddd4j/data/jpa/entity/TenantAwareId.java)                                            | 检查同一业务标识属于不同租户时的标识构造、相等性和仓储查询条件。                                                                       |
| [JpaEncryptFieldListener](src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java)                        | 检查实体生命周期中加解密触发点，再核对数据库值与应用看到的字段值。                                                                     |

## 排查顺序

[JPA 事件仓储](../ddd4j-data-event-store-jpa/AGENTS.md) 通过 `BaseRepositoryImpl` 复用行插入、条件计数和映射。
`JpaAggregateRepository.findList(query, limit)` 保留查询排序并限制结果数，供游标读取使用。事件仓储限制历史改写，普通业务仓储仍可更新与逻辑删除。
`requireTransaction` 校验参与事务，`executeIndependent` 只管理自行开启的本地事务，两者都不负责关闭宿主的 `EntityManager`。

## 业务表审计与删除标记

继承 [AuditEntityBase](src/main/java/io/ddd4j/data/jpa/entity/AuditEntityBase.java) 的实体共用 `created_by`、
`created_time`、`updated_by`、`updated_time`、`deleted` 五列。业务表迁移负责列类型、默认值和数据库的 `ON UPDATE`
规则。接入已有业务表时先核对五列是否齐全。

JPA 首次持久化时补齐毫秒精度的创建时间，已赋值的审计字段原样写入。新记录未赋值的更新时间为空，实体更新时由生命周期回调刷新。创建者和更新者由调用方写入，未提供时为
`0`。逻辑删除通过 `deleted` 保存 `0` 或 `1`，由具体业务仓储决定何时写标记、怎样过滤查询。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                  |
|----------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 仓储暴露实际使用的 EntityManager | [JpaAggregateRepositoryCrudTest](src/test/java/io/ddd4j/data/jpa/JpaAggregateRepositoryCrudTest.java) · `repository_shouldReturnEntityManager`                            |
| 持久化生命周期中继承字段的加解密 | [JpaEncryptFieldListenerContractTest](src/test/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListenerContractTest.java) · `lifecycleEncryptsAndDecryptsInheritedFieldOnly` |

## 回归

优先运行 [JpaAggregateRepositoryCrudTest](src/test/java/io/ddd4j/data/jpa/JpaAggregateRepositoryCrudTest.java)、[JpaEncryptFieldListenerContractTest](src/test/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListenerContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-jpa -am -Dtest=JpaAggregateRepositoryCrudTest,JpaEncryptFieldListenerContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-jpa -am verify
```
