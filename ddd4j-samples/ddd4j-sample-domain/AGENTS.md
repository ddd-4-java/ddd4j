# ddd4j-sample-domain

**下单时从商品选报价，付款时只看订单自己的成交事实。** 交易部分定义商品、订单两个聚合及相应的查询和仓储端口。调用者可以在没有
HTTP、数据库或容器的情况下判断一次支付是否合法。

## 如何判断模型属于哪个业务包

- [商品聚合](src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSpu.java) 只有一套。独立商品入口用 `draft`
  建立一个限量规格，门店入口用 `listPackage` 和 `addSkus`
  建立可报价商品。两者都使用 [GoodsSpuQuery](src/main/java/io/ddd4j/sample/domain/goods/query/GoodsSpuQuery.java)
  。前者用 [GoodsResponse](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/goods/GoodsResponse.java)
  保留原响应，库存与元分换算遵守本入口的契约。
- [User](src/main/java/io/ddd4j/sample/domain/rbac/model/User.java)、[Role](src/main/java/io/ddd4j/sample/domain/rbac/model/Role.java)、[Permission](src/main/java/io/ddd4j/sample/domain/rbac/model/Permission.java)
  均继承 `AggregateRoot<String>`，三个 [仓储接口](src/main/java/io/ddd4j/sample/domain/rbac/repository) 都从 Core 的
  `Repository` 扩展。用户的角色 ID 与角色编码分开保存，角色持有的权限也按 ID 和编码区分。直接权限随用户保留，撤销角色后仍然有效。
- 认证组件使用 `credential()` 读取验证所需的样例口令。HTTP 请求能写入 `password`
  ，响应不能带出口令。授权计算、会话签发和存储选择分别沿应用服务、宿主和仓储端口追踪。

## 谁能改变规格和成交价

改价先在 `GoodsSpu.changePrices` 验证规格归属。`GoodsSku.changePrice`
保留原标识，只有目标规格变价。增加规格时拒绝其他租户、有主键或编码重复的输入。移除规格不能移除最后一个可用规格。未审核的商品不能上架。
`GoodsSpuRepository.lockByCode` 和 `replace` 描述锁定、替换的存储要求，框架细节留在对应适配器。

已经写入的 `TradeOrderItem`
按下单时的报价解释数量、名称和金额。后续商品改名、改价、下架和逻辑删除不修改订单明细。修改此规则时先对照[两笔订单的 HTTP 回归](../ddd4j-sample-spring/README.md#用同一规格验证新旧订单)。

## 修改商品时仅有一套写入语义

下面的回调需要宿主传入已装配的同步 `transactions`。交易目录使用分，示例把一盒茶的售价改为 1600 分。

```java
GoodsSpu changed = transactions.execute(tenant, session -> {
    GoodsSpu tea = session.goods().lockByCode("TEA");
    return tea.changePrices(Map.of("TEA-BOX", 1600L)).update();
});
```

1. 框架通过 `withRepository` 把模型和查询绑定到当前会话。回调外不持有该仓储。读列表可以使用
   `new GoodsSpuQuery(tenant, null).list()`，按编码筛选使用构造器的第二个参数。
2. `changePrices` 返回新对象，保留开始修改时的原快照。`AggregateRoot.update()` 进入具体仓储的 `updateById`，与 `replace`
   共用锁定、快照比较、规格差异写入与重读。保存后下一次修改应使用返回的新对象。
3. `requireCurrent`
   检查锁定的父行和子行。冲突时抛出 [GoodsStateConflict](src/main/java/io/ddd4j/sample/domain/goods/exception/GoodsStateConflict.java)
   ，交易可以读取商品报价，商品不依赖订单或授权模型。若另一会话已添加规格，旧对象改名不能隐式删除新规格。跨租户、遗漏子项和部分写失败都不能提交。逻辑删除同时覆盖活动规格，订单明细保留历史成交事实。
4. 响应式入口在 `ReactiveTradeSession.execute` 的回调里串接
   `goods.lockByCode(code).flatMap(current -> goods.replace(current.changePrices(prices)))`。只有组装完整子项的对象才可返回。同步行映射中的
   `restoreHeader` 仅供批量读取中间步骤使用。
5. 条件写入要求业务条件。内存实现对不支持的表达式直接拒绝。不要丢弃条件或在未命中更新时回退为插入。

## RBAC 更新和撤销

[用户更新](../ddd4j-sample-client/src/main/java/io/ddd4j/sample/client/command/UpdateUserCmd.java)
和[角色更新](../ddd4j-sample-client/src/main/java/io/ddd4j/sample/client/command/UpdateRoleCmd.java)
分别表达变更意图。只传显示名应保留禁用状态和授权。传空角色集合表示清空相应关联。不要将带默认值的领域对象直接作为补丁反序列化。角色
ID
与编码分别解析，撤销角色后重新计算继承授权。验证入口见 [RbacAuthorizationTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/rbac/RbacAuthorizationTest.java)。

## 从门店报价创建一笔订单

[GoodsSpu](src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSpu.java)
和 [TradeOrder](src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java)
继承 [AggregateRoot](../../ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java) 并以 `Long` 为主键类型，用
`id()`
暴露数据库身份。商品编码、订单号在租户内定位业务对象。[GoodsSku](src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSku.java)
与 [TradeOrderItem](src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrderItem.java) 跟随各自父对象，应用只通过聚合仓储保存它们。

1. 建档时调用 `GoodsSpu.listPackage`。有效门店、同租户规格和无首尾空白的业务文本是组装条件。门店范围跟随商品保存。
2. 下单时由 [GoodsSpuRepository](src/main/java/io/ddd4j/sample/domain/goods/repository/GoodsSpuRepository.java) 的
   `findOffer(shopId, skuCode)`
   在当前租户内查可售规格。[GoodsSkuOffer](src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSkuOffer.java)
   带回商品和规格的成交信息。客户端只能指定购买目标和数量，不能指定成交单价。
3. `TradeOrderItem.fromOffer` 从报价复制快照。行号从 1 开始，数量必须为正，行小计用 `Math.multiplyExact`，总额用
   `Math.addExact`。[CatalogService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)
   的 `place` 把报价和写订单放入同一事务。

在已经取得 `session` 的回调内，一行订单可以这样创建。示例假设 `tenant` 和 `shopId` 已经校验，`skuCode` 是这个门店出售的规格。

```java
GoodsSkuOffer offer = session.goods().findOffer(shopId, skuCode);
TradeOrderItem item = TradeOrderItem.fromOffer(tenant, 1, offer, 2L);
TradeOrder order = TradeOrder.place(tenant, orderNo, shopId, List.of(item));
return session.orders().save(order);
```

`place`
拒绝空明细和其他租户的子项。初始订单待支付、履约待处理、退款未发起。应用层用已保存的结果生成 [TradeOrderPlaced](src/main/java/io/ddd4j/sample/domain/trade/event/TradeOrderPlaced.java)
，这样事件可以带上真实主键。

## 三种状态分别回答什么问题

```mermaid
stateDiagram-v2
    [*] --> AWAITING_PAYMENT : 下单
    AWAITING_PAYMENT --> CONFIRMED : 足额确认
    CONFIRMED --> CONFIRMED : 原键同额重试
    AWAITING_PAYMENT --> CANCELLED : 取消
    CONFIRMED --> CANCELLED : 未履约完成时取消
    CANCELLED --> CANCELLED : 重复取消
```

图中只画 `orderState`。履约写 `fulfillmentState`，退款写 `refundState`。不要把已履约订单的 `orderState` 改成 `FULFILLED`。

| 入口                                      | 成功后的变化                                                                                                                                                                                           | 重试或拒绝                                                                                                                                                                                        |
|-------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `confirmPayment(amountCent, paidAt, key)` | 实付等于总额减商家优惠，优惠缺省为零。成功时登记 [TradeOrderPaymentConfirmed](src/main/java/io/ddd4j/sample/domain/trade/event/TradeOrderPaymentConfirmed.java)                                        | 键和金额都匹配时返回当前聚合，由支付响应单独恢复首次快照。金额不符或当前不可付款抛出 [TradeOrderStateConflict](src/main/java/io/ddd4j/sample/domain/trade/exception/TradeOrderStateConflict.java) |
| `cancel()`                                | 待支付、已创建或已确认的订单，履约未完成时可以取消。已确认且实付大于零才把退款改为 `PROCESSING`，登记 [TradeOrderCancelled](src/main/java/io/ddd4j/sample/domain/trade/event/TradeOrderCancelled.java) | 已取消直接返回。已履约不能再取消                                                                                                                                                                  |
| `fulfill()`                               | 已确认且履约为 `PENDING` 或 `PARTIAL` 时完成履约，登记 [TradeOrderFulfilled](src/main/java/io/ddd4j/sample/domain/trade/event/TradeOrderFulfilled.java)                                                | 已确认且已履约返回原对象。未支付不能履约                                                                                                                                                          |

**返回同一实例有业务含义。** 应用用 `changed == previous` 判断重试，跳过更新和发布。单纯复制一个字段相等的新对象会改变这条路径。

### 从支付结果区分历史和当前状态

`TradeOrder.confirmPayment` 在锁内校验金额与请求键，首次更新原子保存摘要和首次审计。重试不能把已取消的订单重新变为已确认。应用在交易提交后调用
`paymentSnapshot()`
，仅对响应重建首次确认状态。查询订单时仍使用当前状态。新增订单必须先写待支付状态，已确认的历史订单没有凭据时不能推算丢失的审计信息。详见[升级与回放约定](../README.md#payment-receipt)。

连续调用 `confirmPayment(...).fulfill()` 时，新对象按顺序接收尚未提取的支付事件和履约事件。调用方应持有最后一个返回对象，
`pullDomainEvents()`
只提取一次。失败事务不发布，已提取的事件不会随下一次状态变化再次出现。参见 [AggregateInvariantTest](../ddd4j-sample-app/src/test/java/io/ddd4j/sample/app/AggregateInvariantTest.java)。

## 恢复、查找和加锁

- 从数据库读回时先拿齐同租户的明细，再调用 `restore`
  并传入已存在的正数主键。聚合持有独立的明细集合。改价后查历史订单仍要得到下单时的名称和单价。行映射见 [CatalogRows](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogRows.java)。
- [GoodsSpuQuery](src/main/java/io/ddd4j/sample/domain/goods/query/GoodsSpuQuery.java) 的构造顺序是
  `tenantId, spuCode`，[TradeOrderQuery](src/main/java/io/ddd4j/sample/domain/trade/query/TradeOrderQuery.java) 是
  `tenantId, orderNo`。两者分别继承 [Query](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/Query.java)
  并指定对应的聚合泛型。两个查询分别放在 `domain.goods.query` 和 `domain.trade.query`
  ，由本模块发布。仓储泛型和应用处理器必须引用同一类型。[注册关系](../AGENTS.md#registry)解释了为何复制一个同字段的
  Query 会影响反向查找。
- [TradeSession](src/main/java/io/ddd4j/sample/domain/trade/repository/TradeSession.java) 只给当前事务暴露 `goods()` 和
  `orders()`。[TradeOrderRepository](src/main/java/io/ddd4j/sample/domain/trade/repository/TradeOrderRepository.java) 的
  `findByOrderNo` 用于观察，`lockByOrderNo` 用于状态迁移。默认 `findMatching` 在 `findList` 上与可选业务编号取交集。同步和响应式实现都应保持租户约束。

- [ReactiveTradeSession.execute](src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeSession.java)
  把同一租户的 [商品仓储](src/main/java/io/ddd4j/sample/domain/goods/repository/ReactiveGoodsSpuRepository.java)
  和 [订单仓储](src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeOrderRepository.java) 交给回调。回调返回
  `Mono`
  ，调用方只在提交后收到结果。连接获取、回滚和释放由 [R2dbcTradeSession](../ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)
  处理。仓储端口只表达业务所需操作，领域包不引入数据库驱动。

## 修改规则后怎样验证

本模块的跨层验收在启动模块。[CatalogArchitectureTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java)
中 `aggregatesRejectChildrenFromAnotherTenant` 与 `restoredAggregateOwnsItsItemCollection`
分别检查创建与恢复。[CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java)
中 `cancellationAndFulfillmentUseTheSeparateTradeStates` 检查状态独立性，
`paymentUpdatesTradeFactsAndPreservesTheOriginalSnapshot` 检查支付后快照。用 [本线 JDK](../README.md#runtime-lines) 和 Docker 从仓库根目录运行。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-bootstrap -am verify
```
