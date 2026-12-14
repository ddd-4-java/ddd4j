# Panache 业务仓储

普通单表仓储可以是空类。泛型依次声明聚合、PO、默认查询和主键，宿主在当前事务中绑定仓储实例。Panache 从宿主提供的行仓储取得
EntityManager，并从 JPA 元数据识别主键。实体继承本模块的 `TenantAwareEntity`。Criteria
查询和条件更新复用 [JPA 模块](../ddd4j-data-jpa/AGENTS.md) 的实现，宿主继续提供事务与持久化上下文。

```java
final class Configs extends BaseRepositoryImpl<Config, ConfigPO, ConfigQuery, Long> {}
final class ConfigQuery extends Query<Config> {
    String configCode;
}

var configs = BaseRepositoryImpl.bind(Configs.class, configRows, tenantId);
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

同名 JavaBean 属性默认用 `BeanKit` 转换。不可变聚合或属性异名时覆盖 `toPersistenceObject` 和 `toModel`。聚合调用继承的
`save`、`getById`、`updateById`、`saveOrUpdate`、`removeById` 和批量方法。数据对象可直接调用 `insertData`、`findDataById`、
`updateDataById`、`deleteDataById`。查询返回当前持久化上下文中的实体。新增使用新实体，更新传入带有完整业务字段的对象，允许把可空字段写成
null。

宿主界定事务。仓储实例绑定当前租户，更新和删除先锁定租户内的活动记录。更新保留主键、租户和创建审计，更新时间由实体回调处理。订单用例使用
Quarkus 和
MySQL，验证仅声明构造器的子类可以实际写入和读取聚合、操作数据对象，以及批量操作、租户隔离和事务回滚。[订单契约](src/test/java/io/ddd4j/data/panache/OrderPanacheTest.java)

## 容器内的事件和消息仓储

[PanacheAggregateRepository](src/main/java/io/ddd4j/data/panache/repository/PanacheAggregateRepository.java)
定义仓储契约，`AbstractPanacheAggregateRepository` 保留普通实体的租户绑定。专用仓储继承 `BaseRepositoryImpl`
，持久化前检查当前实体管理器是否已加入事务。
[事件](../ddd4j-data-event-store-panache/AGENTS.md)使用含租户的复合主键，[消息](../ddd4j-data-mq-store-panache/AGENTS.md)
沿用 JPA 消息表生成主键。
两类实体共用 `TenantAuditedRow` 读取租户和删除标志。不要向消息写入应用业务实体的租户赋值和逻辑删除规则。
