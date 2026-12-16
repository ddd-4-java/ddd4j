# ddd4j-sample-infrastructure-jpa

## Spring MVC 与 Helidon 共用资源本地事务

业务命令由同步的 `CatalogService`
编排。[JpaTradeSession](src/main/java/io/ddd4j/sample/infrastructure/jpa/JpaTradeSession.java)
为一个宿主实例创建一个实体管理器工厂，显式登记四种实体。
每次 `execute` 都新建 EntityManager，由 `JpaAggregateRepository.executeIndependent` 划定本次提交边界。
两个仓储通过 `BaseRepositoryImpl.bind` 使用同一实体管理器和租户。宿主销毁时关闭入口，外部数据源仍由提供者管理。

## 为什么使用 AuditEntityBase

[共享四表](../ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/V1_0_0__catalog_trade.sql)
的主键是数据库自增的 `id`。
JPA 模块的 `TenantAwareEntity` 使用 `TenantAwareId`
复合主键。这里保留表结构，由 [GoodsSpuEntity](src/main/java/io/ddd4j/sample/infrastructure/jpa/entity/GoodsSpuEntity.java)
和 [TradeOrderEntity](src/main/java/io/ddd4j/sample/infrastructure/jpa/entity/TradeOrderEntity.java)
等四种实体继承 `AuditEntityBase`，将租户列映射为不可更新，主键采用 `IDENTITY`。租户与主键的复合外键约束子表。

再看 [GoodsSkuEntity](src/main/java/io/ddd4j/sample/infrastructure/jpa/entity/GoodsSkuEntity.java)
和 [TradeOrderItemEntity](src/main/java/io/ddd4j/sample/infrastructure/jpa/entity/TradeOrderItemEntity.java)
。子行保存父键值，父实体上的只读关联负责加载。不要把 `@JoinColumn` 改成另一条写入路径。查询和更新仍要明确租户与 `deleted`
条件。表的约束见 [商品交易脚本](../ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/V1_0_0__catalog_trade.sql)。

## 如何在没有 Spring Data 的情况下启动

将本模块作为宿主唯一的同步提供者，准备 MySQL
驱动和专用数据源。[CatalogDatabase](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)
通过[服务文件](src/main/resources/META-INF/services/io.ddd4j.sample.infrastructure.CatalogDatabase$Adapter) 找到
`JpaTradeSession`。Hibernate 配置使用 `JAKARTA_NON_JTA_DATASOURCE`，四个实体通过 `addAnnotatedClass` 登记，无需猜测宿主扫描范围。

```java
try (TradeSession.Transactions tx = CatalogDatabase.open(source)) {
    return tx.execute(tenant,
            session -> session.orders().findByOrderNo(orderNo));
}
```

工厂在 `transactions(source)` 中创建。上面的示例适用于独立调用，常驻宿主应复用事务入口到停止时。每次 `execute`
独立创建和关闭实体管理器。外层有其他事务时，不能据此宣称两个操作一定原子提交。

## 一个实体管理器中的两套仓储

[JpaGoodsSpuRepository](src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/JpaGoodsSpuRepository.java) 组合商品端口和
`JpaAggregateRepository`，[JpaTradeOrderRepository](src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/JpaTradeOrderRepository.java)
以 `TradeOrder, TradeOrderEntity, TradeOrderQuery, Long` 绑定订单。实现类继承同泛型的 `BaseRepositoryImpl`，由 `bind`
注入当前实体管理器和租户。普通筛选可走 `findFirst` 等父类方法。以下操作需要交易语义。

```mermaid
flowchart TD
    T["executeIndependent"] --> G["商品与规格联查，FOR SHARE"]
    G --> P["insertData 保存订单"]
    P --> I["以父键 persist 明细"]
    I --> F["flush 后 detach 主行"]
    F --> R["findById 重新取主行和明细"]
    R --> C["回调结束后提交"]
    I -->|约束失败| X["事务回滚并关闭 EntityManager"]
```

- [JpaGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/impl/JpaGoodsSpuRepositoryImpl.java)
  的门店报价使用原生 SQL 核对同租户、有效行、上架、库存模式和 JSON 门店范围。读到快照前保持共享锁。
- [JpaTradeOrderRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/impl/JpaTradeOrderRepositoryImpl.java)
  写入时显式持久化子行，再刷新并分离主行。若直接返回刚插入的主实体，一级缓存中的集合可能没有本次新增的明细。`flush`
  将更改同步到数据库，事务仍有可能回滚。
- `lockByOrderNo` 以租户、单号和活动行查询，使用 `PESSIMISTIC_WRITE`。`updateById` 比较锁定后的记录与订单编辑前快照，执行限定租户、主键、活动行的状态更新，再用
  `refresh` 同步一级缓存。`payment_key_hash IS NULL` 保护首次确认，支付请求摘要、操作人和时间随支付状态一次写入。取消和履约不改这三列，也不写成交明细。
- 列表利用 `SUBSELECT` 取出关联集合，`@SQLRestriction` 剔除删除行，`@OrderBy` 固定行序。实体管理器关闭前转换为领域对象，避免把延迟加载集合暴露给控制器。

## 如果要给支付增加可写属性

先确认该值属于订单主行，再同时核对 [CatalogRows](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogRows.java)
、实体映射和 `updateById` 的两条受限更新语句。仅在 `toPersistenceObject`
里增加字段会影响新建，但已有订单的状态更新不会经过这次转换。取消和履约也经过同一更新方法，验证时要一起检查未变化的金额、明细和创建审计。

核对实体审计字段时读 [AuditEntityBase](../../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/entity/AuditEntityBase.java)
，核对独立提交读 [JpaAggregateRepository](../../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/JpaAggregateRepository.java)
，仓储绑定与通用 CRUD
见 [BaseRepositoryImpl](../../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/impl/BaseRepositoryImpl.java)。

## 用现有场景验证

[NativeBasicOrderTest](../ddd4j-sample-helidon/src/test/java/io/ddd4j/sample/helidon/NativeBasicOrderTest.java)
在 MySQL
上执行共享仓储契约。[SpringOrderHttpTest](../ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java)
用 JPA 验证 MVC
的下单、重启和租户隔离。[SpringWebFluxHttpTest](../ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/webflux/SpringWebFluxHttpTest.java)
用独立 JPA 工厂读取 R2DBC 写入的订单。

从根目录用 Docker 运行。若 WebFlux 写入后只有 JPA 读取失败，先比对两端使用的库、租户与 `CatalogRows` 列映射，再检查实体缓存。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-helidon,ddd4j-samples/ddd4j-sample-spring -am verify
```

## 商品改价时怎样保留原规格

[JpaGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/impl/JpaGoodsSpuRepositoryImpl.java)
在 `replace`
中对照已锁定的商品和领域方法返回的结果。[SkuChanges](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/SkuChanges.java)
根据主键和归属识别新增、修改及移除项。`lockRow` 按租户和商品编码取得写锁。`lockSkus`
按租户和商品主键锁定有效子行。此前已加载的规格先脱离持久化上下文，防止一级缓存掩盖并发写入。规格按子行 ID
找到当前的受管实体。修改原行、标记删除和新增持久化在请求的 `EntityManager` 内完成。`flush` 后解除主实体绑定再读取，避免把变更前的只读规格集合放回缓存。
`flush` 不代表事务已经提交。

用两笔订单验证同一规格改价前后的成交快照。再提交含无效规格的整批调价，确认库中没有部分更新。删除商品后，原订单仍能查到成交明细。见[验收示例](../ddd4j-sample-spring/README.md#用同一规格验证新旧订单)。

用 `session.goods().findByCode(code).changePrices(prices).update()` 验证充血路径。仓储在同一事务中进入 `replace`
，对比商品与规格的原始快照。用旧商品名称覆盖后来新增的规格会触发冲突，外层事务应整体回滚。直接删除商品经过 `deleteGoods`
，订单仅允许取消。首次支付响应和历史记录的限制见[共享迁移约定](../ddd4j-sample-infrastructure-common/AGENTS.md#四表契约与同步入口)。
