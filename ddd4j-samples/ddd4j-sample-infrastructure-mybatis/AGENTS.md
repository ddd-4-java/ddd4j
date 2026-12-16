# ddd4j-sample-infrastructure-mybatis

## Micronaut 和 Dropwizard 如何共享交易

[MybatisTradeSession](src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java) 为每次同步用例打开
`openSession(false)`。商品、规格、订单、明细四个 Mapper 取自同一会话，
两套仓储使用 `Scope.SCOPED`。回调成功才提交。出现重复 SKU 或其他异常，关闭未提交的会话并恢复调用者的租户上下文。

## 从一个 Mapper 方法找到真正执行的 SQL

[提供者声明](src/main/resources/META-INF/services/io.ddd4j.sample.infrastructure.CatalogDatabase$Adapter)
让 [CatalogDatabase](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)
找到会话工厂。`transactions` 使用 `JdbcTransactionFactory`、下划线转驼峰配置与 `Ddd4jMybatisConfigurer`，逐个注册四个
Mapper。排查映射缺失时先区分注解语句与同包 XML。

| 业务操作           | 维护入口                                                                                                                                                                                                                           | 重点核对                                                                                                                                                             |
|--------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 商品、规格入库     | [GoodsSpuMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatis/mapper/GoodsSpuMapper.java)、[GoodsSkuMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatis/mapper/GoodsSkuMapper.java)                               | [GoodsSpuPO](src/main/java/io/ddd4j/sample/infrastructure/mybatis/entity/GoodsSpuPO.java) 先写入，规格引用生成的商品 ID。重复规格不得留下孤立商品                    |
| 门店取价           | [GoodsSpuMapper.xml](src/main/resources/io/ddd4j/sample/infrastructure/mybatis/mapper/GoodsSpuMapper.xml)                                                                                                                          | 联查有效的 SKU 和商品，在物理表上按租户、门店、上架条件取得共享锁                                                                                                    |
| 主表增删查改       | [TradeOrderMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatis/mapper/TradeOrderMapper.java)                                                                                                                              | `MybatisCrudMapper<TradeOrderPO>` 的实现使用注解。`@Options` 回填 `id`，行级删除只更新标志，主键读取还检查租户和有效行。业务订单仓储禁止直接删除，取消由领域操作完成 |
| 锁定、改变订单状态 | [TradeOrderMapper.xml](src/main/resources/io/ddd4j/sample/infrastructure/mybatis/mapper/TradeOrderMapper.xml)                                                                                                                      | `lockByOrderNo` 以租户、单号和 `deleted = 0` 定位并执行 `FOR UPDATE`，`updateTradeState` 仅修改交易状态、支付和更新审计相关列                                        |
| 批量读子项         | [TradeOrderItemMapper.xml](src/main/resources/io/ddd4j/sample/infrastructure/mybatis/mapper/TradeOrderItemMapper.xml) 与 [GoodsSkuMapper.xml](src/main/resources/io/ddd4j/sample/infrastructure/mybatis/mapper/GoodsSkuMapper.xml) | 按父键集合读取，不能在转换每条主行时再次发起查询                                                                                                                     |

## 继承后需要自己完成的工作

[MybatisGoodsSpuRepository](src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/MybatisGoodsSpuRepository.java)
与 [MybatisTradeOrderRepository](src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/MybatisTradeOrderRepository.java)
同时继承领域端口和原生 MyBatis 的 `MybatisAggregateRepository`。订单实现继承
`BaseRepositoryImpl<TradeOrderMapper, TradeOrder, TradeOrderPO, TradeOrderQuery, Long>`。首个泛型是主表
Mapper，[TradeOrderItemMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatis/mapper/TradeOrderItemMapper.java)
只做子表协作。四种 PO 使用
`TenantAwareEntity`，[TradeOrderPO](src/main/java/io/ddd4j/sample/infrastructure/mybatis/entity/TradeOrderPO.java)
通过共享行接口连接领域快照。

```mermaid
flowchart LR
    A["findByOrderNo"] --> Q["findFirst 复用 Query"]
    B["lockByOrderNo"] --> L["Mapper XML 锁定主行"]
    Q --> C["convert 收集主键"]
    L --> C
    C --> D["children 一次读取明细"]
    D --> G["按父键分组，按主行顺序 restore"]
```

[MybatisTradeOrderRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/impl/MybatisTradeOrderRepositoryImpl.java)
的 `save` 调用 `insertData`，随后写明细并按生成键重读。`updateById` 先核对聚合租户，`updateTradeState` 影响行数必须为
1，否则抛出 [TradeOrderStateConflict](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/exception/TradeOrderStateConflict.java)
。对于列表中的组合条件和排序，沿用基础层查询，避免在转换阶段截掉数据。商品侧对应 [MybatisGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/impl/MybatisGoodsSpuRepositoryImpl.java)。

## Mapper 是怎样进入作用域的

订单仓储构造器先执行 `super(Scope.SCOPED)`，再 `setBaseMapper(mapper)`。工厂可以复用，仓储实例只能用于创建它的会话。
`CatalogDatabase.inSession` 在执行回调前绑定商品和订单仓储，回调结束后恢复原绑定。

下面是 [CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 中组合条件的使用方式。传入
`null` 表示不强制指定商品编码，条件中的属性名来自聚合而非数据库列名。

```java
GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
query.ors("spuCode", "other", "spuName", "Lunch");
return session.goods().findList(query);
```

如果没有任何候选值匹配却返回了全部商品，先查条件如何传到基础查询层。若只有子项跨租户，再检查 XML 的 `scopeTenant`。

检查原生 MyBatis
的 [MybatisAggregateRepository](../../ddd4j-data/ddd4j-data-mybatis/src/main/java/io/ddd4j/data/mybatis/repository/MybatisAggregateRepository.java)
与 [BaseRepositoryImpl](../../ddd4j-data/ddd4j-data-mybatis/src/main/java/io/ddd4j/data/mybatis/repository/impl/BaseRepositoryImpl.java)
时，先区分 Mapper 的 SQL
与仓储的聚合转换。租户与审计字段沿 [TenantAwareEntity](../../ddd4j-data/ddd4j-data-mybatis/src/main/java/io/ddd4j/data/mybatis/entity/TenantAwareEntity.java)
查找。

## 为什么有的语句取 scopeTenant，有的传 tenant

普通查询的 `TENANT` 绑定通过 `MybatisTradeSession.tenant()` 读取当前上下文。锁定 SQL 用仓储传入的租户。更新语句还要核对行内
`tenantId`。三者都来自同一事务，禁止用请求正文重设。锁住订单后要在同一回调中完成转换和更新。

```java
return transactions.execute(tenant, session -> {
    TradeOrder order = session.orders().lockByOrderNo(orderNo);
    TradeOrder changed = order.cancel();
    return changed == order ? order : session.orders().updateById(changed);
});
```

这段只演示锁与更新的生命周期。正式取消请求走 [CatalogService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)
的 `change`，由应用带出事件并在提交后发布。

## 从实际宿主验证

[CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 的
`databaseTranslatesDuplicateSkuAndRollsBackItsParent`、`excludesRowsOutsideTheRequestedAlternatives` 和
`catalogTransactionScopesAndRestoresTenant` 分别定位回滚、条件分组和作用域。HTTP
装配看 [MicronautOrderControllerTest](../ddd4j-sample-micronaut/src/test/java/io/ddd4j/sample/micronaut/MicronautOrderControllerTest.java)
和 [NativeDefaultTest](../ddd4j-sample-dropwizard/src/test/java/io/ddd4j/sample/dropwizard/NativeDefaultTest.java)。从根目录用
Docker 运行。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-bootstrap,ddd4j-samples/ddd4j-sample-micronaut,ddd4j-samples/ddd4j-sample-dropwizard -am verify
```

## 商品改价时怎样保留原规格

[MybatisGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/impl/MybatisGoodsSpuRepositoryImpl.java)
在 `replace`
中对照已锁定的商品和领域方法返回的结果。[SkuChanges](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/SkuChanges.java)
根据主键和归属识别新增、修改及移除项。`GoodsSpuMapper.xml` 中 `lockByCode` 将租户、业务编码、未删除条件和 `FOR UPDATE`
放在同一查询内。主表沿用 `updateDataById`。明细 Mapper 更新 SKU 时限定当前商品和租户，单条影响行数不为 1 就抛错。`removeSku`
缺省规格 ID 只用于整件商品的逻辑删除。所有 Mapper 使用当前 `SqlSession`。

用两笔订单验证同一规格改价前后的成交快照。再提交含无效规格的整批调价，确认库中没有部分更新。删除商品后，原订单仍能查到成交明细。见[验收示例](../ddd4j-sample-spring/README.md#用同一规格验证新旧订单)。

## 为什么通用写入仍经过聚合

原生 MyBatis 的单表保存或更新无法处理规格和明细。样例在 `insertOrUpdate` 按主键是否存在决定建档或更新。已持久化对象通过
`updateById` 进入完整写入，找不到原主键不能新增。条件命中还要核对聚合主键。商品的 `lockByCode` 与 `lockChildren`
绕过会话缓存，分别锁定当前主行与规格，编辑前快照过期时在写入前拒绝。

订单状态更新经 `updateTradeState(row, firstPayment)` 选择 XML 分支。首次支付要求 `payment_key_hash IS NULL`
，同一条语句写摘要、操作人和支付时间。之后履约和取消不再修改这三列。原键同金额重试只重建首次响应，已有库需按[共享约定](../ddd4j-sample-infrastructure-common/AGENTS.md#四表契约与同步入口)
核对迁移，历史支付事实不能补造。
