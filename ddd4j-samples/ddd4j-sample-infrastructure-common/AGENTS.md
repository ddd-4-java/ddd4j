# ddd4j-sample-infrastructure-common

## 共享内存仓储的使用范围

[InMemoryGoodsSpuRepository](src/main/java/io/ddd4j/sample/infrastructure/goods/InMemoryGoodsSpuRepository.java)
保存完整的不可变 `GoodsSpu` 和一个限量 `GoodsSku`。替换前在同一个临界区校验原始快照，禁止用旧对象覆盖新价格。
`GoodsSpuQuery` 调用期间的仓储绑定由应用服务管理。内存商品不写交易四表，重启后不会恢复。

单规格接口的价格单位为元，比较时按分计算。列表、计数、分页、条件更新与条件删除统一读取 Core 的 `getWhereConditions()`，声明字段和
Lambda 等值条件都会生效。仓储拒绝空条件写入、未支持的属性或操作符以及 OR 条件。更新还必须命中聚合主键。逻辑删除后仍能按编号读取
`DELETED`
，不会隐式恢复为在售。对应回归见 [StandaloneGoodsTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/goods/StandaloneGoodsTest.java)。

[InMemoryUserRepository](src/main/java/io/ddd4j/sample/infrastructure/rbac/InMemoryUserRepository.java)
按用户标识保存并按登录名查询。[InMemoryRoleRepository](src/main/java/io/ddd4j/sample/infrastructure/rbac/InMemoryRoleRepository.java)
和 [InMemoryPermissionRepository](src/main/java/io/ddd4j/sample/infrastructure/rbac/InMemoryPermissionRepository.java)
把主键查找与编码查找分开。每个应用持有自己的仓储实例，测试可以清空并重建数据。这里不启动 Guice、CDI 或认证后端，也不实现交易仓储的
SPI。五个持久化技术包仍分别归各自的基础设施工件。

## 四表契约与同步入口

五个基础模块的测试资源都指向 [V1_0_0__catalog_trade.sql](src/main/resources/db/catalog-trade/V1_0_0__catalog_trade.sql)。
仓储契约测试和 HTTP 样例从本模块读取同一份 DDL。四表使用自增主键和租户内唯一业务编号。
`goods_sku` 与 `trade_order_item` 的复合外键确保父子记录属于同一租户。审计列和逻辑删除标志随行读回。

[CatalogSchema](src/main/java/io/ddd4j/sample/infrastructure/CatalogSchema.java) 读取固定脚本，在建表语句加上缺表才创建的条件。
同步路径在业务事务外执行，R2DBC 使用独立初始化连接。两者在建表后检查 `trade_order`
的支付凭据列。三列都缺失时执行 [V1_0_1__trade_order_payment_receipt.sql](src/main/resources/db/catalog-trade/V1_0_1__trade_order_payment_receipt.sql)
，三列齐全时跳过，部分存在时终止初始化并报告迁移不完整。外部迁移工具按顺序执行两版脚本。

支付确认将 `payment_key_hash`、`payment_confirmed_by`、`payment_confirmed_time`
与状态、金额和更新时间在同一次更新写入。摘要来自首次请求键，操作人来自可信事务上下文，首次更新时间与支付时间一致。履约、取消只改变当前记录，原请求键和金额重试由 [TradeOrder.paymentSnapshot](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java)
还原首次确认响应，不回写状态。历史订单没有原始请求摘要和支付审计，迁移不会猜测或回填。仅当仍处于已确认、待履约、无退款状态且金额一致时，旧订单可以返回现有记录。

[CatalogRows](src/main/java/io/ddd4j/sample/infrastructure/CatalogRows.java) 约定四种行的读写字段、JSON 数组和聚合恢复方式。
先读取主行和明细，再调用 `restore`，避免回放建单操作。下单后目录价格发生变化，历史明细仍必须保留成交时的名称和单价。

## 为什么选择同步实现时只加载一个提供者

[CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java) 把已有
`DataSource` 或连接参数交给 [CatalogDatabase](src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)。
`open(url, username, password)` 只接受 `jdbc:mysql://` 地址。同步驱动由宿主提供。`open(source)` 按以下顺序工作。

```mermaid
flowchart TD
    S["ServiceLoader.load(Adapter.class)"] --> N{"提供者数量"}
    N -->|零或多个| X["抛出配置异常，尚未初始化表"]
    N -->|一个| D["initializeSchema 借用连接顺序执行 DDL"]
    D --> F["Adapter.transactions(source)"]
    F --> T["execute 进入租户作用域"]
    T --> W["实现建立事务，inSession 绑定两个仓储"]
    W -->|成功| C["提交后返回应用"]
    W -->|异常| R["具体实现回滚"]
    C --> U["恢复先前上下文"]
    R --> U
```

同步实现分别在自己的 `META-INF/services`
中声明 [MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)、[MybatisPlusTradeSession](../ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java)、[JpaTradeSession](../ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/JpaTradeSession.java)
或 [PanacheTradeSession](../ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/PanacheTradeSession.java)
。没有提供者时先检查宿主运行依赖，打包后才失败时再检查服务描述文件是否丢失或引入多份。[R2dbcTradeSession](../ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)
单独创建连接，只复用脚本与行映射，不参与这里的提供者选择。

从调用回调继续往下读时，按资源找提交位置。原生 [MyBatis](../ddd4j-sample-infrastructure-mybatis/AGENTS.md)
和 [MyBatis-Plus](../ddd4j-sample-infrastructure-mybatisplus/AGENTS.md)
提交会话，[JPA](../ddd4j-sample-infrastructure-jpa/AGENTS.md)
提交资源本地事务，[Panache](../ddd4j-sample-infrastructure-panache/AGENTS.md) 提交
JTA。[R2DBC](../ddd4j-sample-infrastructure-r2dbc/AGENTS.md) 有独立的连接与取消路径。

## 直接用事务端口读取同一租户的订单

```java
try (TradeSession.Transactions transactions = CatalogDatabase.open(source)) {
    return transactions.execute(tenant,
            session -> session.orders().findByOrderNo(orderNo));
}
```

示例展示短生命周期用法。服务进程可复用 `transactions`，每次调用传入本次租户。`CatalogDatabase.execute` 在独立作用域安装租户并恢复调用者状态。
`inSession` 依次调用商品与订单仓储的 `withRepository`
，把当前会话暴露给业务回调。[RepositoryRegistry](../../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/RepositoryRegistry.java)
在回调内能找到本次仓储，离开回调后恢复原绑定。不要将回调拿到的会话、仓储或实体管理器保存到全局变量。

只有底层异常链中 MySQL 错误码为 1062 的 `SQLException`
才转换为 [DuplicateTradeKey](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/exception/DuplicateTradeKey.java)
。普通 SQL 故障要保留原异常。这里既不代替 MyBatis 提交会话，也不代替 JPA 或 JTA 划定提交边界。

## 四种行如何还原两个聚合

| 行接口              | 关键约束                                           | 常见改动的检查点                                                   |
|---------------------|----------------------------------------------------|--------------------------------------------------------------------|
| `GoodsSpuRow`       | 租户与 `spu_code` 唯一                             | 可用门店以字符串列表编码为 JSON，写入和报价 SQL 的门店值类型要一致 |
| `GoodsSkuRow`       | 租户与 `sku_code` 唯一，父键为 `tenant_id, spu_id` | `copyFrom` 接收已生成的商品主键，重复规格须回滚商品                |
| `TradeOrderRow`     | 租户与 `order_no` 唯一                             | 保存总额、优惠和交易状态，读回时将明细传给 `restore`               |
| `TradeOrderItemRow` | 租户、订单和行号唯一，同时约束同租户的订单与 SKU   | 保存下单时的成交信息，按行号还原，不以目录当前值覆盖               |

修改列映射要同时核对脚本、行接口的 `copyFrom` 与 `restore`、五个实现的读写列和审计类型。初始化只补缺表，已有库的列变化需要单独处理。验证脚本请使用专用空库，避免在业务库运行样例。

## 如何验收

从 [CatalogPersistenceAssertions](../ddd4j-sample-testkit/src/main/java/io/ddd4j/sample/testkit/CatalogPersistenceAssertions.java)
检查重复规格、跨租户、同一订单并发确认和成交明细。跨技术栈互读由 [SpringOrderHttpTest](../ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java)
验证。
[CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 还核对四张表的列数和字段注释。

从仓库根目录运行真实消费方。只选本模块不能证明建表、回滚和跨技术读取。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-bootstrap,ddd4j-samples/ddd4j-sample-spring -am verify
```

## 同一规格在五种实现里怎样保持身份

[SkuChanges](src/main/java/io/ddd4j/sample/infrastructure/SkuChanges.java) 接收锁定后的商品与待保存的新聚合，先核对主键、租户和商品编码，再用
`requireCurrent`
比较编辑起点与锁定后的完整聚合，最后才按规格主键计算差异。新增规格不得携带已有主键。更新项必须属于当前商品，规格编码不能偷换。原有规格未再出现时，只向适配器提供待逻辑删除的主键。SQL、审计写入、事务提交及响应式取消由各持久化模块处理。此处不持有会话，也不启动事务。

同步写入通过 `CatalogRows.operatorId()` 读取已认证的数字操作人，匿名示例为 0。不要使用客户端提交的创建者、更新者或用户头覆盖审计字段。

## 条件写入与充血调用

在 `CatalogDatabase.inSession` 绑定的回调里，`goods.changePrices(prices).update()` 调用具体仓储的 `updateById`，复用
`replace` 的规格差异处理。`goods.delete()` 经 `deleteGoods` 同步标记商品和规格。批量调用也必须保留父子身份、事务与冲突判断。

[CatalogWrites](src/main/java/io/ddd4j/sample/infrastructure/CatalogWrites.java)
让条件写入先经过领域查询。空条件、只有租户或删除标记的条件会被拒绝。更新还须命中目标聚合的主键，条件删除逐个经过完整的商品删除路径。订单走取消业务操作，保留成交明细。R2DBC
复用条件范围判断，实际查询和写入均在同一订阅内完成。
