# ddd4j-sample-micronaut

## 支付请求经过 HTTP 幂等与领域幂等两层

[CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/CatalogTradeController.java) 接收 Micronaut
注入的数据库配置和发布器，经 [CatalogRuntime.start](../ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java)
取得共享
API。调用付款还会把租户、单号、请求内容带给共享交易入口。[MicronautSampleIdempotencyCache](src/main/java/io/ddd4j/sample/micronaut/MicronautSampleIdempotencyCache.java)
在容器中注册有时限的命名缓存，并在 Bean 销毁时注销。这决定 HTTP 层可识别重复请求的时间范围。

超过缓存窗口后，订单能否再次确认仍由 [TradeOrder.confirmPayment](../ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)
根据已存状态与金额判断。改前者关注请求键和容器生命周期，改后者关注领域状态。两种机制不能替代对方。

交易接入位置见 [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/CatalogTradeController.java) → [CatalogApi](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)。

提交 `POST /api/orders/{orderNo}` 后，从 `GET /api/orders/{orderNo}` 读取已保存的明细。两件单价 1250 分的商品应得到 2500
分总额。用另一租户查询同一订单号应得到 404。改成交价算法进入共享领域与应用模块，HTTP 层保留租户及入参映射。

本地 HTTP 回归先以 REQUIRED 启动：无令牌写入应返回 401。随后以 OPTIONAL 连接同一数据库，匿名读取应得到先前支付的 2500
分。该用例还检查普通模式没有装配 ProjectionRunner 或 EventStore。下方无凭证探针适用于允许匿名的配置。

## 按改动定位源码

| 源码入口                                                                                                        | 维护时关注的行为                                                                     |
|-----------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------|
| [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/CatalogTradeController.java)                   | 跟随 Micronaut 的路由参数和请求头进入共享 API，再核对 Reply 的状态及响应体如何返回。 |
| [MicronautSampleIdempotencyCache](src/main/java/io/ddd4j/sample/micronaut/MicronautSampleIdempotencyCache.java) | 追踪示例缓存的创建与释放。支付重试问题应同时保留幂等键和注册该缓存的应用实例。       |
| [AuthenticationController](src/main/java/io/ddd4j/sample/micronaut/AuthenticationController.java)               | 凭据端点和交易端点分别定位。交易路由缺失时先确认加载的是哪个控制器。                 |

## 排查顺序

同一租户的支付重试与另一个租户的同号订单需独立观察，才能区分缓存键与仓储过滤的问题。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                                |
|----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录和匿名交易使用相同四表 | [MicronautOrderControllerTest](src/test/java/io/ddd4j/sample/micronaut/MicronautOrderControllerTest.java) · `authenticatedAndAnonymousCatalogTradeUseTheSameFourTables` |

## 从实际入口验收

框架启动参数见 [Micronaut 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```

探针会写入测试商品和订单。模块回归见 [MicronautOrderControllerTest](src/test/java/io/ddd4j/sample/micronaut/MicronautOrderControllerTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-micronaut -am verify
```
