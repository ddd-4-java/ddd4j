# ddd4j-sample-app

**一次命令需要哪些数据、哪些动作应当一起提交、何时发出通知，都从 [CatalogService](src/main/java/io/ddd4j/sample/app/CatalogService.java)
开始读。** HTTP
把请求转成命令，应用组织用例，状态是否合法交给 [TradeOrder](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java)
判断。这里的构造参数让测试能够替换事务、发布器和时钟。

## 交易、独立商品和授权的用例边界

交易业务沿下文的 `CatalogService`
检查。独立商品演示调用 [GoodsApplicationService](src/main/java/io/ddd4j/sample/app/goods/GoodsApplicationService.java)
。创建时检查名称、编码、价格、库存和重复编码，查询用 `withRepository(GoodsSpu.class, repository, query::page)`
在调用期间绑定仓储。普通入口用 `products` 保留原错误码，商品状态与交易目录的可售规格互不影响。独立入口以 `GoodsSpu.draft`
建立一个限量 SKU。通过 `rename`、`changePrices` 和 `changeStatus` 产生新快照，再由充血 `update()`
持久化。金额由元精确转换成分，无法精确表示的价格拒绝写入。

[RbacService](src/main/java/io/ddd4j/sample/app/rbac/RbacService.java) 只通过领域端口查用户、角色和权限。
`computeEffectivePermissions` 先加入直接权限，再分别按 ID 和编码解析角色。`getRoleList` 和 `getPermissionList` 供身份后端读取。
`login` 为 Javalin 的令牌入口服务，`loginWithPrincipal` 同时交回令牌与身份，`authenticate` 校验使用登录名的账户。宿主决定返回的
JSON 和认证失败的 HTTP 状态。

改授权时核对 [SharedRbacTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/rbac/SharedRbacTest.java)，尤其是角色
ID 碰巧等于另一个角色编码的情况。把两条索引合并会让只读用户取得管理员权限。

## 选对命令和执行入口

[CatalogCommands](src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java) 注册下面四类命令。增加写用例时同时核对
`supportedCommands` 和 `execute`。若只增加命令类，命令总线找不到对应处理分支。

| 业务输入                                                                                                                                                                                                                             | 应用入口         | 在一次交易里做什么                                                      |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------|-------------------------------------------------------------------------|
| [CreateGoodsSpuCmd](../ddd4j-sample-client/src/main/java/io/ddd4j/sample/client/command/CreateGoodsSpuCmd.java)                                                                                                                      | `create`         | `goodsFor` 组装商品与规格，通过 `session.goods().save` 一起落库         |
| [PlaceTradeOrderCmd](../ddd4j-sample-client/src/main/java/io/ddd4j/sample/client/command/PlaceTradeOrderCmd.java) 和 [TradeOrderItemCmd](../ddd4j-sample-client/src/main/java/io/ddd4j/sample/client/command/TradeOrderItemCmd.java) | `place`          | 校验门店与行项，按请求顺序 `findOffer`，从 1 编行号，保存订单与成交明细 |
| [ConfirmTradePaymentCmd](../ddd4j-sample-client/src/main/java/io/ddd4j/sample/client/command/ConfirmTradePaymentCmd.java)                                                                                                            | `confirmPayment` | 校验租户、单号、非负分值，借助时钟构造支付转换，先锁定再确认            |
| [ChangeTradeOrderCmd](../ddd4j-sample-client/src/main/java/io/ddd4j/sample/client/command/ChangeTradeOrderCmd.java)                                                                                                                  | `change`         | 由动作选择取消或履约，复用同一条锁定和保存路径                          |

例如，在已装配的 `service` 上分别确认和读取一笔订单。`amountCent` 取订单应付分值，两个调用各有事务边界。

```java
TradeOrder paid = service.confirmPayment(
        new ConfirmTradePaymentCmd(tenant, orderNo, amountCent));
TradeOrder stored = service.order(new TradeOrderQuery(tenant, orderNo));
```

## 商品维护如何复用同一套领域行为

`CatalogService.modify` 在当前租户事务中调用 `session.goods().lockByCode(code)`，再把聚合交给改名、上下架、增删规格或调价方法。只有得到完整有效的聚合后才执行
`replace`。删除也先锁定目标，保留历史成交行。报价读取与维护的锁要在同一事务连接上使用，避免订单拿到一半新价、一半旧价。

`goodsFilter`、`orderFilter` 和 `batchFilter` 把传输参数转为领域条件。列表按父记录 ID 倒序，批量读取按商品编码升序。同步事务内执行
`query.page()` 或 `query.list()`。响应式服务在订阅中调用对应仓储，不能通过全局注册表查找阻塞仓储。应用层返回业务结果，缓存、HTTP
业务码和权限映射留给入口。

## 支付重复了，先确认上一次走到了哪里

```mermaid
sequenceDiagram
  participant C as CatalogService
  participant T as 租户事务
  participant A as TradeOrder
  participant P as 领域事件发布器
  C->>T: 按单号锁定订单
  T->>A: confirmPayment(金额, 时间, 幂等键)
  alt 已确认且原键和金额都相同
    A-->>T: 原订单
    T-->>C: 不更新，无新事件
    C->>A: paymentSnapshot() 恢复首次确认结果
  else 首次合法付款
    A-->>T: 已确认订单和事件
    T-->>C: 保存并提交，返回事件
    C->>P: 发布已提交变更的事件
  else 状态、请求键或金额冲突
    A-->>T: TradeOrderStateConflict
    T-->>C: 事务失败
  end
```

`change`
调用 [TradeSession](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/TradeSession.java) 的
`Transactions.execute`，先执行 `lockByOrderNo`，再对已锁定状态做转换。返回原实例就构造空事件结果。发生变化才 `updateById` 并
`pullDomainEvents`。提交完成后遍历结果的事件。发布器在这个阶段抛错时，重新读取订单可见已提交状态。原键同额重试不会补发先前失败的通知。

### 哪些事件有可靠投递

三参数构造器走提交后通知。扩展构造器要求 `eventWriter` 和 `integrationEventMapper` 成对提供，启用后还需有效目的地。`place`
保存订单后在回调内映射 [TradeOrderPlaced](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/event/TradeOrderPlaced.java)
，由 [TradeOrderIntegrationEventMapper](src/main/java/io/ddd4j/sample/app/integration/TradeOrderIntegrationEventMapper.java)
生成含租户、单号、总额和明细数的信封，再调用 `append`。宿主必须让 writer 参与同一业务事务。回调提交后仍调用领域发布器。这条可选
Outbox 路径只出现在下单，不能把它推及付款或所有宿主。

## 查主表还是查投影

- [GoodsSpuQueryHandler](src/main/java/io/ddd4j/sample/app/executor/GoodsSpuQueryHandler.java)
  和 [TradeOrderQueryHandler](src/main/java/io/ddd4j/sample/app/executor/TradeOrderQueryHandler.java) 进入 `goods` 和
  `order`。单条读取要求业务编号。存在组合条件或排序时走列表路径后取首条，无结果抛 `NoSuchElementException`。
- `listGoods` 和 `listOrders` 接受必填租户及可选编号。通过查询对象上的属性引用设置比较、模糊匹配、集合、空值或多列排序，再调用
  `findMatching`
  。编号与额外条件同时生效，租户范围不能扩大。可参考 [CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java)
  的 `excludesRowsOutsideTheRequestedAlternatives`。
- [CatalogOrderView](src/main/java/io/ddd4j/sample/app/projection/CatalogOrderView.java)
  用租户和单号两层键保存 [TradeOrderSnapshot](src/main/java/io/ddd4j/sample/app/projection/TradeOrderSnapshot.java)
  和 [TradeOrderItemSnapshot](src/main/java/io/ddd4j/sample/app/projection/TradeOrderItemSnapshot.java)。`rebuild`
  把读已提交订单和转换放进同一键的
  `compute`。[ProjectedTradeOrderQuery](src/main/java/io/ddd4j/sample/app/projection/ProjectedTradeOrderQuery.java)
  只读内存，未构建时抛出“订单尚未投影”。`handleEvents` 收到的是重建请求，空 cron 和空事件类型不会自动刷新支付结果。

例如在应用内按业务属性排序。`spuCode` 允许为空，但 `tenant` 应来自可信的调用上下文。单笔入口 `goods(query)` 仍要求具体编号。

```java
GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
query.orderByDesc(GoodsSpu::getSpuCode);
List<GoodsSpu> goods = service.listGoods(query);
```

## 修改后检查哪条路径

[ReactiveCatalogService](src/main/java/io/ddd4j/sample/app/ReactiveCatalogService.java) 复用 `goodsFor`、`validateOrder`、
`validateItem`、`payment`、`transition`。改输入约束时保持这组函数可供两条路径调用。

[ReactiveCatalogCommands](src/main/java/io/ddd4j/sample/app/executor/ReactiveCatalogCommands.java)
接收[同一批命令](../ddd4j-sample-client/AGENTS.md)
。支付用例在 [ReactiveTradeSession.execute](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeSession.java)
的回调中锁定订单、执行领域转换，只在状态改变时写入。事务提交后，外层 `doOnNext` 发布事件。宿主负责订阅，R2DBC 实现管理连接。CQRS
模式的显式重建由 [ReactiveOrderView](src/main/java/io/ddd4j/sample/app/projection/ReactiveOrderView.java) 按租户和订单串行化。

| 需要证明的行为                     | 直接查看                                                                                                                                                                                                   |
|------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 提交后通知失败、重试不重复发布     | [CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 的 `paymentRetryAfterPostCommitPublicationFailureDoesNotPublishTwice`                                    |
| 同一键的重建不能被旧读取覆盖       | [CatalogArchitectureTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java) 的 `concurrentRebuildCannotReadTheSameKeyBeforeOlderRebuildPublishes`                      |
| 可靠事件映射、异常回滚和 JSON 语义 | [ReliableCatalogServiceTest](src/test/java/io/ddd4j/sample/app/ReliableCatalogServiceTest.java)、[TradeOrderJsonValueContractTest](src/test/java/io/ddd4j/sample/app/TradeOrderJsonValueContractTest.java) |
| 确认丢失、重复投递、消费回滚       | [ReliableOrderEndToEndTest](src/test/java/io/ddd4j/sample/app/integration/ReliableOrderEndToEndTest.java)，区分真实 Kafka、RabbitMQ 和 MySQL 的容器用例与本地断言                                          |

从仓库根目录执行，分别核对以上具名用例的执行和跳过数。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-app,ddd4j-samples/ddd4j-sample-bootstrap,ddd4j-samples/ddd4j-sample-infrastructure-r2dbc -am verify
```
