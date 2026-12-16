# ddd4j-sample-client

## 调用方需要知道哪些输入

本模块提供交易命令、明细输入、HTTP 分页参数和对外视图。调用方只需引入 [client 工件](pom.xml)
即可构造命令，无需依赖订单聚合、数据库驱动或宿主。其中命令类位于 `io.ddd4j.sample.client.command`。

| 契约                                                                                               | 由谁提供数据                                                               | 不能交给请求方的决定                             |
|----------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------|--------------------------------------------------|
| [CreateGoodsSpuCmd](src/main/java/io/ddd4j/sample/client/command/CreateGoodsSpuCmd.java)           | 入口绑定 tenantId、spuCode，正文提供商品、规格、门店与售价                 | 租户与路径编码不能被请求体覆盖                   |
| [PlaceTradeOrderCmd](src/main/java/io/ddd4j/sample/client/command/PlaceTradeOrderCmd.java)         | 入口绑定 tenantId、orderNo，正文提供 shopId 和有序的 items                 | 请求不能自行指定成交价或订单总额                 |
| [TradeOrderItemCmd](src/main/java/io/ddd4j/sample/client/command/TradeOrderItemCmd.java)           | 单个明细输入为 skuCode、quantity                                           | 行号按请求顺序生成，名称与单价从已锁定的报价复制 |
| [ConfirmTradePaymentCmd](src/main/java/io/ddd4j/sample/client/command/ConfirmTradePaymentCmd.java) | 构造顺序为 tenantId、orderNo、paidAmountCent、idempotencyKey，金额单位为分 | 支付重试、金额冲突和状态转换由订单判断           |
| [ChangeTradeOrderCmd](src/main/java/io/ddd4j/sample/client/command/ChangeTradeOrderCmd.java)       | 构造顺序为 tenantId、orderNo、action，动作为 CANCEL 或 FULFILL             | 允许的前置状态由聚合校验                         |

## 同一商品的两种建档方式

`CreateGoodsSpuCmd` 的单规格正文保留 `skuCode`、`skuName`、`salePriceCent`
。多规格将三个字段移入 [SkuInput](src/main/java/io/ddd4j/sample/client/command/SkuInput.java)
数组。两种模式各自省略未使用的字段，不能把同一规格提交两次。可用下面的正文核对多规格输入。

```json
{"spuName":"Lunch","shopId":7,"skus":[
  {"skuCode":"S1","skuName":"Weekday","salePriceCent":1250},
  {"skuCode":"S2","skuName":"Weekend","salePriceCent":1600}
]}
```

[UpdateGoodsCmd](src/main/java/io/ddd4j/sample/client/command/UpdateGoodsCmd.java) 为不同操作接收 `spuName`、`onSale`、
`skus` 或 `prices`
。由已授权路由决定具体操作，不允许用单个任意字段更新接口绕过上下架和调价权限。请求支付时 [PaymentInput](src/main/java/io/ddd4j/sample/client/command/PaymentInput.java)
校验整分，拒绝浮点数和数字字符串。路径单号与租户随后补入付款命令。

## 为什么有两个 Query

[CatalogPageQuery](src/main/java/io/ddd4j/sample/client/query/CatalogPageQuery.java) 供 HTTP 绑定 `page`、`size`、`name` 和
`state`，默认第一页、20 条，单页最多 100 条。它不连接仓储。应用层构建带租户的领域
Query，在事务内分页。商品详情和订单详情分别用 [GoodsSpuVO](src/main/java/io/ddd4j/sample/client/vo/GoodsSpuVO.java)、[TradeOrderVO](src/main/java/io/ddd4j/sample/client/vo/TradeOrderVO.java)
提供规格和成交明细。认证端点的 [LoginVO](src/main/java/io/ddd4j/sample/client/vo/LoginVO.java) 只承载登录响应。

## 新增或调整输入

先确认输入是否已经由路径或认证上下文提供。商品和下单命令上的 `@JsonIgnore`
保护这些字段，保留正文往返与覆盖拒绝断言。新增命令时同时核对 [CatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java)
和 [ReactiveCatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/ReactiveCatalogCommands.java)
的支持类型和分派分支。普通明细输入不独立注册为命令。

依赖聚合泛型的 [GoodsSpuQuery](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/query/GoodsSpuQuery.java)
和 [TradeOrderQuery](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/query/TradeOrderQuery.java)
留在领域层。不要给 client 增加 domain 依赖或复制同名查询。HTTP
的幂等键与错误映射由 [adapter](../ddd4j-sample-adapter-http/AGENTS.md) 处理。

从 [TradeOrderJsonValueContractTest](../ddd4j-sample-app/src/test/java/io/ddd4j/sample/app/TradeOrderJsonValueContractTest.java)
检查 JSON
字段，再用 [CatalogArchitectureTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java)
确认命令与聚合来自不同制品。只构建本模块不能证明 HTTP 绑定与支付行为正确。
