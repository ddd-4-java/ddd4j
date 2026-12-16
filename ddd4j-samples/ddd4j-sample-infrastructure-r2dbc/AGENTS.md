# ddd4j-sample-infrastructure-r2dbc

## 从订阅进入交易

Vert.x 四组入口和 WebFlux
回归用例使用 [ReactiveCatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)
。路由调用命令总线取得冷发布者，HTTP 宿主完成订阅。
[ReactiveCatalogService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/ReactiveCatalogService.java) 复用
`CatalogService` 的输入校验和领域转换。报价按请求顺序读取，聚合计算成交金额和决定状态变更。
`TradeOrderPlaced` 和支付等事件只在收到提交后的结果时发布。同一请求键与金额重试时，领域层保留当前订单，应用层重建首次支付响应，跳过写入和发布。

## 配置和最短接入路径

`R2dbcTradeSession.open()` 优先读取 `CATALOG_R2DBC_URL`，空白时回退 `CATALOG_JDBC_URL`。凭据取自 `CATALOG_DB_USER` 与
`CATALOG_DB_PASSWORD`。[R2dbcTradeSession](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java) 接受
`r2dbc:mysql://`、`r2dbcs:mysql://`。兼容路径会把 `jdbc:mysql://` 转为 R2DBC 地址并去掉问号后的 JDBC 参数。如需明确的驱动选项，传入原生
R2DBC 地址。

宿主启动时通过 `ReactiveCatalogRuntime.start(R2dbcTradeSession.open(), publisher)` 装配并保存
API。该模块实现 [ReactiveTradeSession](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeSession.java)
及两个响应式仓储端口。API 属于 adapter，命令执行与投影属于 app，基础设施无需依赖这两层。下面是宿主已经持有 `api`
时的支付调用，返回值继续交给 Vert.x 的 HTTP 边界。

```java
Mono<Reply> payment = api.confirmPayment(
        idempotencyKey, tenant, orderNo, body);
return payment;
```

[ReactiveCatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogEndpoints.java)
负责四参入口，[ReactiveCatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/ReactiveCatalogCommands.java)
分派命令。`invoke` 使用 `Mono.fromCallable` 延迟执行并将结果映射为 `Reply`
，解析错误和已知业务异常按 [CatalogResponse](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/response/CatalogResponse.java)
处理。不要在业务层手工 `subscribe` 后提前返回成功。

## 一次订阅内发生什么

```mermaid
sequenceDiagram
    participant H as HTTP 宿主
    participant S as R2dbcTradeSession
    participant T as R2dbcTransactions
    participant R as 两个聚合仓储
    H->>S: 订阅用例
    S->>S: 等待独立初始化连接执行四表 DDL
    S->>T: 打开业务连接和事务
    T->>R: bind 同一连接、同一租户
    R->>R: Context 内执行报价和写入
    alt 回调成功
        R-->>T: 返回交易结果
        T-->>H: 提交后发布事件并返回
    else 写入失败或事务中取消
        T->>T: 回滚并释放连接
    end
```

`ready` 用 `usingWhen` 管理初始化连接，以 `concatMap` 串行执行语句并缓存完成信号。业务连接在 `ready.then` 之后分配。
`BaseRepositoryImpl.bind` 创建两个仓储，`contextWrite(orders::withRepository)` 和 `contextWrite(goods::withRepository)`
将反向查找限制在当前订阅。这里只映射错误码为 1062 的 R2DBC 重复键。

## 继承基础能力后怎样补齐聚合

[R2dbcGoodsSpuRepository](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/R2dbcGoodsSpuRepository.java)
与 [R2dbcTradeOrderRepository](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/R2dbcTradeOrderRepository.java)
继承 `R2dbcAggregateRepository`。后者及其基础实现使用
`TradeOrder, TradeOrderPO, TradeOrderQuery, Long`。[GoodsSpuPO](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/entity/GoodsSpuPO.java)、[GoodsSkuPO](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/entity/GoodsSkuPO.java)、[TradeOrderPO](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/entity/TradeOrderPO.java)、[TradeOrderItemPO](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/entity/TradeOrderItemPO.java)
复用 `TenantAwareEntity` 和行转换。不要让返回 `Mono` 或 `Flux` 的仓储实现同步端口。

| 场景 | 实现要点                                                                                                                                                                                                                                                                     |
|------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 下单 | [R2dbcGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/impl/R2dbcGoodsSpuRepositoryImpl.java) 用 `FOR SHARE` 读当前门店可售报价。应用按请求顺序 `concatMap`，生成有序快照。主行 `insertData` 返回后逐条写明细，再延迟重读               |
| 读取 | [R2dbcTradeOrderRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/impl/R2dbcTradeOrderRepositoryImpl.java) 的 `toModel` 先产出无明细的主对象。`findById`、`findByIds`、`findFirst`、`findList`、`list` 和 `page` 再经 `withDetails` 恢复完整订单 |
| 批量 | 先 `collectList` 消费完主结果，再按 256 个父键分批查活动明细，用租户约束并按订单、行号排序。256 限制单次子查询的键数，主结果仍会在内存汇集，大列表应分页                                                                                                                     |
| 支付 | `FOR UPDATE` 直接读取当前订单主行，再补齐不可变的成交明细。更新限定租户、主键和活动标记，受影响行数必须为 1。`changed == previous` 时跳过更新和事件                                                                                                                          |

事务内取消与客户端断连要分开验证。Vert.x 对已经准入的写入有自己的收尾策略，关闭 HTTP 连接不代表取消了数据库订阅。

## 跳过 HTTP 做一次仓储查询

已经持有 `R2dbcTradeSession` 时，回调里直接返回仓储的发布者。查询在订阅时才能找到本次绑定，不能把 `orders` 缓存到字段中供下一次请求复用。

```java
Mono<TradeOrder> result = session.execute(tenant,
        (goods, orders) -> orders.findByOrderNo(orderNo));
```

仓储未命中时完成为空，应用服务用 `switchIfEmpty` 转成业务缺失，HTTP 再映射到 404。`lockByOrderNo` 额外要求事务已开启，仅用于后续准备变更的流程。

本模块行对象的共同基类为 [TenantAwareEntity](../../ddd4j-data/ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/entity/TenantAwareEntity.java)
。方法返回类型以 [R2dbcAggregateRepository](../../ddd4j-data/ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/repository/R2dbcAggregateRepository.java)
为准，连接如何传入仓储见 [BaseRepositoryImpl](../../ddd4j-data/ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/repository/impl/BaseRepositoryImpl.java)。

## 读写分离

[ReactiveOrderView](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/ReactiveOrderView.java)
为同一租户和订单串行执行显式投影。重建前查询返回
404，重建后只返回独立快照。重建时从当前交易转换为 [TradeOrderSnapshot](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/TradeOrderSnapshot.java)。

`cqrs` 建立带投影的 API。每个 `ProjectedTradeOrderQuery` 在 `pending` 中登记本次完成信号，后来的重建等前一次完成。成功才替换快照，
`doFinally` 用当前信号清理并放行等待者。进程重启后需要重新投影。

## 用现有场景验证

[R2dbcCatalogTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java) 用真实 MySQL
验证重复规格、报价门店、租户隔离、并发支付和取消。
[SpringWebFluxHttpTest](../ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/webflux/SpringWebFluxHttpTest.java)
检查非阻塞线程和 JPA 互读。Vert.x 还要保留重启后重新投影、认证上下文清理与断连收尾用例。

重点看 `commitsBeforePublishingAndRollsBackDuplicateSku` 与 `cancellationRollsBackParentAndSkuAndKeepsQueryScope`
。取消要在父子写入后发生，再用同一业务键确认回滚。根目录执行以下命令需要 Docker。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-bootstrap,ddd4j-samples/ddd4j-sample-infrastructure-r2dbc,ddd4j-samples/ddd4j-sample-spring,ddd4j-samples/ddd4j-sample-vertx,ddd4j-samples/ddd4j-sample-vertx-cqrs -am verify
```

## 商品改价时怎样保留原规格

[R2dbcGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/impl/R2dbcGoodsSpuRepositoryImpl.java)
在 `replace`
中对照已锁定的商品和领域方法返回的结果。[SkuChanges](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/SkuChanges.java)
根据主键和归属识别新增、修改及移除项。`lockByCode` 在订阅时检查事务，用 `FOR UPDATE` 直接返回租户内的当前主行和有效规格，防止普通查询重复读取旧快照。
`updateById` 和批量更新都在这条路径比对原始聚合，过期时停止写入。`replace` 从 Reactor Context 取得操作人，以 `concatMap`
在同一连接顺序执行明细更新、移除和新增，最后重新读取。错误和取消由外层事务回滚，不要在明细分支 `subscribe()` 或 `block()`。

用两笔订单验证同一规格改价前后的成交快照。再提交含无效规格的整批调价，确认库中没有部分更新。删除商品后，原订单仍能查到成交明细。见[验收示例](../ddd4j-sample-spring/README.md#用同一规格验证新旧订单)。

## 两种初始化和支付重放

`R2dbcTradeSession.open()`
在初始化连接里按顺序处理四表和 [V1_0_1 支付凭据迁移](../ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/V1_0_1__trade_order_payment_receipt.sql)。
`managed(transactions)` 不执行初始化，接入方必须先迁移到
V1_0_1。旧订单没有可信原始请求键或确认审计时，按[共享约定](../ddd4j-sample-infrastructure-common/AGENTS.md#四表契约与同步入口)
限制重放。

`writeState` 从当前 Reactor Context 取操作人。首次支付在同一条受租户、主键、有效标记和空请求摘要保护的更新内记录摘要、支付操作人和确认时间。后续取消不会覆盖首次支付凭据。
`reactivePaymentSnapshotSurvivesCancellation` 使用两个操作人核对当前状态与原响应，
`reactiveAggregateWritesRejectStaleSnapshots` 核对通用入口变价、旧快照拒绝及删除。
