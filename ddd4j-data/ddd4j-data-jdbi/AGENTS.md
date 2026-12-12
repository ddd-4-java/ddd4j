# Jdbi 业务仓储

`BaseRepositoryImpl<聚合, 持久化行, 默认查询, 主键>` 从具体子类解析这四种类型。下面的单表订单使用自己的 `Order` 模型及 `TradeOrderPO`。按命名约定，持久化行对应 `trade_order`，主键是数据库生成的 `id`。宿主在事务内用 Handle 和租户创建业务仓储。[Jdbi 基类](src/main/java/io/ddd4j/data/jdbi/repository/impl/BaseRepositoryImpl.java)

```java
final class OrderQuery extends Query<Order> {
}

final class Orders extends BaseRepositoryImpl<Order, TradeOrderPO, OrderQuery, Long> {
}
```

宿主用 `inTransaction` 界定业务事务。下面新增订单，使用生成的主键读取，再通过订单自己的行为确认并写回。所有操作使用同一个 Handle。

```java
Order confirmed = jdbi.inTransaction(handle -> {
    var orders = BaseRepositoryImpl.bind(Orders.class, handle, tenantId);
    Order saved = orders.save(draft);
    Order order = orders.getOptById(saved.id()).orElseThrow();
    order.confirm();
    return orders.updateById(order);
});
```

如果领域代码已使用 `draft.save()`，可在同一事务调用 `orders.withRepository(draft::save)`。作用域结束时恢复先前的仓储。直接调用仓储时，`save` 新增，`saveOrUpdate` 根据主键选择操作；`updateById` 只更新匹配的活动行。业务需要直接操作 PO 时，使用 `insertData(row)`、`findDataById(id)`、`updateDataById(id, row)`、`deleteDataById(id)`。[聚合和行级操作](src/main/java/io/ddd4j/data/jdbi/repository/JdbiAggregateRepository.java)

已有表可在行类型上用 `@Table(name = "…")` 指定表名，字段用 `@Column(name = "…")` 指定列。业务预分配主键时，在主键字段声明 `@Id`。显式标注数据库生成的主键时，在 `@Id` 上配合 `@GeneratedValue(strategy = GenerationType.IDENTITY)`。以上注解来自 `jakarta.persistence`；字段可通过 `@Transient` 或 Java 的 `transient` 关键字排除。单表聚合能无参重建时，两处泛型可以都填聚合类型，领域字段可用 `@DomainField(column = "order_state")` 声明显式列名。不可变构造或值对象通过独立 PO 和 `toPersistenceObject`、`toModel` 转换，涉及明细表的操作由业务仓储在同一事务协调。

直接持久化聚合沿用标准订单的五个审计字段。独立 PO 按自身及父类声明的字段管理创建和更新审计。查询、更新和逻辑删除始终过滤租户和活动行，默认列为 `tenant_id`、`deleted`。已有业务表可通过 `@TenantId` 声明租户，在 `deleted` 属性上用 `@Column(name = "del_flag")` 对应实际逻辑删除列，`@OnCreate` 和 `@OnUpdate` 对应实际时间字段。订单回归覆盖不可见记录、预分配主键、生成键、逻辑删除以及回滚。[订单契约](src/test/java/io/ddd4j/data/jdbi/OrderJdbiTest.java)

## 配置查询和技师分页

普通配置仓储声明 `BaseRepositoryImpl<Config, ConfigPO, ConfigQuery, Long>` 即可。业务查询继承 `Query<Config>` 并声明 `String configCode`，条件来自执行时的字段值。事务内可直接调用 `configs.findFirst(query)`。也可以用 `configs.withRepository(query::first)` 按当前聚合类型查找同一仓储；需要使用聚合的 `update()` 时，将查询和更新放在同一个作用域。

技师仓储需要加载预约时，覆盖 `fill(Query<Technician> query, List<Technician> technicians)`。调用方设置 `query.fills("appointment")` 并执行 `page(query)`。基类在同一 Handle 上用相同的租户和筛选条件执行计数与分页查询，只将当前页交给业务一次。业务从这批技师提取预约 ID，以同一 Handle 和租户创建预约仓储，执行一次批量查询后按 ID 挂回。普通查询或空页直接返回。[工单用例](src/test/java/io/ddd4j/data/jdbi/OrderJdbiTest.java)
