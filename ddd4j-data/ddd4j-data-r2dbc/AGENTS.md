# R2DBC 业务仓储

宿主在事务内用 R2DBC Connection 和当前租户创建业务仓储。聚合、持久化行、默认查询和主键类型由子类泛型提供。例如 `Order`
可作为领域聚合，`TradeOrderPO` 按命名约定对应 `trade_order`
。简单单表聚合可直接充当行类型。[R2DBC 基类](src/main/java/io/ddd4j/data/r2dbc/repository/impl/BaseRepositoryImpl.java)

```java
final class OrderQuery extends Query<Order> {
}

final class Orders extends BaseRepositoryImpl<Order, TradeOrderPO, OrderQuery, Long> {
}
```

宿主在 `R2dbcTransactions.execute` 中创建仓储并返回业务链。下面先新增订单，再读取并确认。查询和更新未命中时返回空
Mono；批量保存或查询使用
Flux。事务在成功完成时提交，出错或取消时回滚并释放连接。[事务入口](src/main/java/io/ddd4j/data/r2dbc/transaction/R2dbcTransactions.java)

```java
Mono<Order> confirmed = transactions.execute(connection -> {
    var orders = BaseRepositoryImpl.bind(Orders.class, connection, tenantId);
    return orders.save(draft)
            .flatMap(saved -> orders.getById(saved.id()))
            .flatMap(order -> {
                order.confirm();
                return orders.updateById(order);
            });
});
```

[RowMapping](src/main/java/io/ddd4j/data/r2dbc/repository/impl/RowMapping.java) 根据行字段和 Jakarta Persistence 注解生成单表
SQL。[RowSelection](src/main/java/io/ddd4j/data/r2dbc/repository/impl/RowSelection.java)
让计数和分页使用相同的租户、活动行与业务条件。分组统计按列位置读取并保留别名，不触发关联回填。SQL 始终通过当前 R2DBC 连接执行。

表名与行类命名约定不同时，用 `@Table(name = "…")` 指定。主键默认是数据库生成的 `id`；预分配主键在字段上声明 `@Id`
。显式标注数据库自增主键时，在 `@Id` 字段上配合 `@GeneratedValue(strategy = GenerationType.IDENTITY)`。Java 的 `transient`
字段与标记 `@Transient` 的字段排除在持久化之外。列名与 Java 属性不同可用 `@Column(name = "…")`，直接映射的聚合可用
`@DomainField(column = "order_state")`。不可变构造或值对象通过独立 PO 与 `toPersistenceObject`、`toModel` 重建。行级操作可直接调用
`insertData(row)`、`findDataById(id)`、`updateDataById(id, row)`、
`deleteDataById(id)`。[行级操作](src/main/java/io/ddd4j/data/r2dbc/repository/impl/AbstractR2dbcAggregateRepository.java)

直接持久化聚合沿用标准订单的五个审计字段。独立 PO 按自身及父类声明的字段管理创建和更新审计。查、改、删均按租户及活动标记过滤，默认列为
`tenant_id`、`deleted`。已有业务表可通过 `@TenantId`、`@OnCreate`、`@OnUpdate` 标记实际租户和时间字段。逻辑删除列名称不同于
`deleted` 时，在 `deleted` 属性上注明 `@Column(name = "del_flag")`
。订单回归还覆盖取消事务后再次使用原唯一键写入。[订单契约](src/test/java/io/ddd4j/data/r2dbc/OrderR2dbcTest.java)

## 专用行与连接生命周期

`R2dbcAggregateRepository`
是响应式接口，[AbstractR2dbcAggregateRepository](src/main/java/io/ddd4j/data/r2dbc/repository/impl/AbstractR2dbcAggregateRepository.java)
保留业务连接与租户绑定。业务仓储用 `RowMapping` 生成表操作。[事件](../ddd4j-data-event-store-r2dbc/AGENTS.md)
和[消息](../ddd4j-data-mq-store-r2dbc/AGENTS.md)
仓储继承 `BaseRepositoryImpl`，每次写入显式接收连接、SQL 和参数绑定函数，订阅时校验事务。类型转换不要求先打开连接。
[契约用例](../ddd4j-data-event-store-r2dbc/src/test/java/io/ddd4j/data/event/store/r2dbc/StorageRepositoryContractTest.java)
覆盖类型映射、实例隔离以及非法改写的错误信号。

## 配置查询和技师分页

配置仓储可以是空类。配置查询继承 `Query<Config>`，在自己的 `String configCode` 字段上提供业务值。调用
`configs.findFirst(query).flatMap(...)` 串联条件读取和更新。对响应式仓储，应通过显式实例调用 `findFirst(query)`、
`findList(query)`、`page(query)` 和 `count(query)`，订阅时才向事务连接执行 SQL。

技师仓储要补预约时，覆盖 `Mono<Void> fill(Query<Technician> query, List<Technician> technicians)`。调用方使用
`query.fills("appointment")` 并订阅 `techs.page(query)`。仓储先在同一连接上执行计数，再读出本页，业务从这批技师收集预约
ID，在该连接及同一租户下发起一次批量查询，通过返回的 Publisher
完成装配。未请求填充或当前页为空时直接返回。填充失败或取消沿原事务传递。[工单用例](src/test/java/io/ddd4j/data/r2dbc/OrderR2dbcTest.java)
