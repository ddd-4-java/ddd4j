# ddd4j-sample-order-domain

## 同一笔支付由哪个对象决定结果

[TradeOrder.confirmPayment](src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)
接收分值金额和支付时间。待支付订单只有在实付等于总额扣商家优惠后才能确认。首次成功返回带有 [TradeOrderPaymentConfirmed](src/main/java/io/ddd4j/sample/order/domain/event/TradeOrderPaymentConfirmed.java)
的新订单。已确认且金额相同的重复调用直接返回原对象。其他状态或金额冲突由 [TradeOrderStateConflict](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/exception/TradeOrderStateConflict.java)
表达。这项约定同时决定了下游应该更新几次、发布几次事件。

[CatalogService.confirmPayment](../ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java)
在仓储事务里装载聚合并调用这个方法。HTTP 幂等键能挡住部分重复请求，领域判断仍对所有调用者成立，包括命令执行器。修改金额、状态或重复支付规则，应先在这里定义合法转换，再让持久化和
API 适配消费结果。

维护商品与订单两个聚合，SKU 和订单明细归各自聚合。恢复已有订单时要拥有独立的明细集合，拒绝跨租户子项。支付、取消、履约的状态迁移放在
TradeOrder。成交价与名称从下单快照读取，避免后续商品修改改变历史订单。

实现入口见 [TradeOrder](src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)、[GoodsSpu](src/main/java/io/ddd4j/sample/order/domain/model/GoodsSpu.java)、[TradeOrderItem](src/main/java/io/ddd4j/sample/order/domain/model/TradeOrderItem.java)。

GoodsSkuOffer 是从目录选购规格时使用的领域对象。四表的业务模型为
GoodsSpu、GoodsSku、TradeOrder、TradeOrderItem。调整报价对象时要沿下单路径核对实际保存的明细快照。

## 按改动定位源码

| 源码入口                                                                                             | 维护时关注的行为                                                                         |
|------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [TradeOrder](src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)                       | 从下单或快照恢复进入订单聚合。核对支付、取消和履约前置状态，以及成功迁移产生的领域事件。 |
| [GoodsSpu](src/main/java/io/ddd4j/sample/order/domain/model/GoodsSpu.java)                           | 商品和 SKU 的可用性与属性约束从聚合入口判断。遇到下单失败先保留实际选取的商品及 SKU。    |
| [TradeOrderRepository](src/main/java/io/ddd4j/sample/order/domain/gateway/TradeOrderRepository.java) | 应用服务通过仓储契约保存和恢复聚合。调整领域对象时检查仓储重建需要哪些字段。             |

## 排查顺序

单独核对新建和从已有快照恢复的对象。恢复历史订单的过程不应被当成一次新下单。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                              |
|----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 拒绝其他租户的聚合子项     | [CatalogArchitectureTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java) · `aggregatesRejectChildrenFromAnotherTenant` |
| 交易事务结束时恢复外层租户 | [CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java) · `catalogTransactionScopesAndRestoresTenant`               |

## 回归

优先运行 [CatalogArchitectureTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java)、[CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java)
。这些用例位于 ddd4j-sample-order-start，从仓库根目录选择该模块。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am -Dtest=CatalogArchitectureTest,CatalogTradeTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
