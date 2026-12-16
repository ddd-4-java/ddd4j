# ddd4j-sample-infrastructure-panache

## Quarkus 由谁持有事务

四个 Quarkus 入口由宿主 POM 引入本模块。Jandex 索引让 Arc 在构建期间发现实体和两个行仓储，
[GoodsSpuRows](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/GoodsSpuRows.java)
和 [TradeOrderRows](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/TradeOrderRows.java) 使用
`PanacheRepositoryBase`，获取当前 JTA 事务中的实体管理器。
[PanacheTradeSession](src/main/java/io/ddd4j/sample/infrastructure/panache/PanacheTradeSession.java) 通过 Arc 取用行仓储，在
`PanacheTransactions.requiringNew` 内创建与当前租户绑定的聚合仓储。
应用服务返回到事件发布步骤时，该次 JTA 提交已经完成。

## 先确认容器增强和数据源

本模块以[服务声明](src/main/resources/META-INF/services/io.ddd4j.sample.infrastructure.CatalogDatabase$Adapter)
接入 [CatalogDatabase](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)
。从普通 Java 进程直接构造会话不会建立 Quarkus 的 Arc 和 JTA
环境。用 [默认宿主配置](../ddd4j-sample-quarkus/src/main/resources/application.properties) 和 [构建插件](pom.xml) 对照以下条件。

| 现象                         | 首先检查                                                                             |
|------------------------------|--------------------------------------------------------------------------------------|
| Arc 无法解析行仓储           | 本模块的 `jandex-maven-plugin` 是否把行仓储纳入构建索引，宿主是否引入这个实现        |
| 运行时不认识实体或基类       | `quarkus.hibernate-orm.packages` 同时覆盖样例实体包与 `io.ddd4j.data.panache.entity` |
| 初始化成功但首条查询找不到表 | 初始化连接和 Agroal 是否都指向 `catalog.jdbc.url` 对应的库，账号配置是否一致         |
| 表结构被意外改变             | 专用四表脚本由样例初始化，ORM 建表策略保持 `none`，加载脚本保持 `no-file`            |

`catalog.db.user` 和 `catalog.db.password` 由宿主注入。Hibernate、Agroal 和增强插件沿用项目的 Quarkus 版本管理。

## 为什么需要行仓储和聚合仓储

```mermaid
flowchart LR
    A["Arc 获取 TradeOrderRows"] --> B["PanacheTransactions.requiringNew"]
    B --> C["BaseRepositoryImpl.bind 绑定行仓储和租户"]
    C --> D["PanacheTradeOrderRepositoryImpl"]
    D --> E["rows.getEntityManager 取得事务资源"]
    E --> F["主行、子行与锁"]
    F --> G["恢复聚合并结束 JTA"]
```

- [GoodsSpuRows](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/GoodsSpuRows.java)、[TradeOrderRows](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/TradeOrderRows.java)
  提供 Quarkus 增强后的行操作。`PanacheTradeSession` 通过 Arc 获取两者。在回调中按当前租户绑定新的业务仓储，不能把租户写到共享行仓储上。
- [PanacheGoodsSpuRepository](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/PanacheGoodsSpuRepository.java)
  和 [PanacheTradeOrderRepository](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/PanacheTradeOrderRepository.java)
  把领域接口与 `PanacheAggregateRepository` 组合。订单的 `BaseRepositoryImpl` 绑定
  `TradeOrder, TradeOrderEntity, TradeOrderQuery, Long`。按编号查用 `findFirst`，支付必须走加锁入口。
- [GoodsSpuEntity](src/main/java/io/ddd4j/sample/infrastructure/panache/entity/GoodsSpuEntity.java)、[GoodsSkuEntity](src/main/java/io/ddd4j/sample/infrastructure/panache/entity/GoodsSkuEntity.java)、[TradeOrderEntity](src/main/java/io/ddd4j/sample/infrastructure/panache/entity/TradeOrderEntity.java)、[TradeOrderItemEntity](src/main/java/io/ddd4j/sample/infrastructure/panache/entity/TradeOrderItemEntity.java)
  都复用 Panache 的 `TenantAwareEntity` 和共享行转换。主键按 `IDENTITY` 生成。关联使用只读外键映射，明细按行号加载并排除已删除行。

## 在当前 JTA 回调里组装仓储

以下调用摘自 `PanacheTradeSession`。`goods` 和 `orders` 是 Arc 提供的行仓储，`tenant` 是本次命令所属租户，`work` 是应用传入的回调。

```java
CatalogDatabase.inSession(
        BaseRepositoryImpl.bind(PanacheGoodsSpuRepositoryImpl.class, goods, tenant),
        BaseRepositoryImpl.bind(PanacheTradeOrderRepositoryImpl.class, orders, tenant),
        work);
```

外层 `CatalogDatabase.execute` 建立租户作用域，`PanacheTransactions.requiringNew` 建立 JTA 事务。
`transactions(DataSource source)` 内实际取用的是 Arc 行仓储。只更换传给初始化入口的 `source` 不会把 Panache 切到另一个数据源。

从 [TenantAwareEntity](../../ddd4j-data/ddd4j-data-panache/src/main/java/io/ddd4j/data/panache/entity/TenantAwareEntity.java)
检查实体继承，从 [PanacheAggregateRepository](../../ddd4j-data/ddd4j-data-panache/src/main/java/io/ddd4j/data/panache/repository/PanacheAggregateRepository.java)
检查接口泛型，行仓储如何绑定到当前聚合见 [BaseRepositoryImpl](../../ddd4j-data/ddd4j-data-panache/src/main/java/io/ddd4j/data/panache/repository/impl/BaseRepositoryImpl.java)。

## 下单、支付与故障处理

[PanacheGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/impl/PanacheGoodsSpuRepositoryImpl.java)
在 JTA
内查询门店报价。[PanacheTradeOrderRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/impl/PanacheTradeOrderRepositoryImpl.java)
用 `insertData` 得到订单主键，显式 `persist` 各子行，再 `flush`、`detach` 并读回完整聚合。任一子行失败都应退出当前事务，禁止在异常分支吞错后继续提交。

支付按租户、单号和活动标记加
`PESSIMISTIC_WRITE`。[PanacheTradeOrderRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/impl/PanacheTradeOrderRepositoryImpl.java)
在锁内比对原始订单，使用当前 JTA 事务执行带租户、主键和活动标记的更新，并刷新托管对象。首次支付额外要求
`payment_key_hash IS NULL`，同时写请求摘要、操作人和确认时间。后续履约、取消保留这三列。`requiringNew`
为本次工作建立独立边界。调用方自己的事务后来回滚时，不能假设这里的提交也会撤销。

## 用现有场景验证

[QuarkusCatalogHttpTest](../ddd4j-sample-quarkus/src/test/java/io/ddd4j/sample/quarkus/QuarkusCatalogHttpTest.java)
在真实 CDI 容器内校验 Bearer、支付事件、重试与仓储契约。需保留 Quarkus 测试资源提供的专用 MySQL 连接。

从根目录验证默认交易和 CQRS
宿主。[CatalogDatabaseResource](../ddd4j-sample-quarkus/src/test/java/io/ddd4j/sample/quarkus/CatalogDatabaseResource.java)
提供测试库，[QuarkusCatalogCqrsHttpTest](../ddd4j-sample-quarkus-cqrs/src/test/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCatalogCqrsHttpTest.java)
另行验收显式投影。仅构建行仓储所在的 jar 无法验证增强和事务。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-quarkus,ddd4j-samples/ddd4j-sample-quarkus-cqrs -am verify
```

## 商品改价时怎样保留原规格

[PanacheGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/panache/repository/impl/PanacheGoodsSpuRepositoryImpl.java)
在 `replace`
中对照已锁定的商品和领域方法返回的结果。[SkuChanges](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/SkuChanges.java)
根据主键和归属识别新增、修改及移除项。`lockRow` 获取当前租户的商品写锁，`lockSkus` 再按父键锁定最新规格，避免复用先前普通查询的旧对象。
`update()` 与 `saveOrUpdate()` 对已有商品都进入 `replace`。只有编辑前状态与锁定结果一致，才能在 JTA
持久化上下文更新已有规格、标记移除项、持久化新规格。逻辑删除商品也在这个事务中标记子行。不要在仓储中独立提交，也不要在
Quarkus HTTP 资源里另起一套 EntityManager。

用两笔订单验证同一规格改价前后的成交快照。再提交含无效规格的整批调价，确认库中没有部分更新。删除商品后，原订单仍能查到成交明细。见[验收示例](../ddd4j-sample-spring/README.md#用同一规格验证新旧订单)。

Quarkus 宿主回归要同时覆盖充血删除和批量更新。Panache
的批量入口逐个调用聚合更新，任一商品发生冲突都由事务回滚。订单通过取消保留成交记录。若接入已有数据源，先按[共享迁移约定](../ddd4j-sample-infrastructure-common/AGENTS.md#四表契约与同步入口)
核对支付凭据。缺少原凭据的历史订单不能凭当前履约状态重建首次支付响应。
