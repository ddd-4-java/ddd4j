# ddd4j-sample-spring

## 同一控制器如何服务 MVC 和 WebFlux

[CatalogTradeController](src/main/java/io/ddd4j/sample/spring/CatalogTradeController.java) 从 Spring
环境取得数据库配置并装配 [CatalogRuntime.start](../ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java)
，交易方法构造返回 `Mono<ResponseEntity<JsonNode>>` 的操作。同步 JDBC 工作在订阅后交给 `boundedElastic`
，再将共享 [Reply](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/Reply.java) 转为 HTTP
状态与正文。真正的业务写入发生在订阅并执行该段工作时。

[SampleReactiveConfiguration](src/main/java/io/ddd4j/sample/spring/SampleReactiveConfiguration.java) 承接响应式 Web
配置。若两种 Web 模式行为不同，从订阅时是否仍有正确请求信息与调度位置找差异。若两边均出现相同的金额冲突，则从共享支付命令和聚合继续追踪。

交易接入位置见 [CatalogTradeController](src/main/java/io/ddd4j/sample/spring/CatalogTradeController.java) → [CatalogApi](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)。

提交 `POST /api/orders/{orderNo}` 后，从 `GET /api/orders/{orderNo}` 读取已保存的明细。两件单价 1250 分的商品应得到 2500
分总额。用另一租户查询同一订单号应得到 404。改成交价算法进入共享领域与应用模块，HTTP 层保留租户及入参映射。

默认 profile 为 `catalog-trade`。MVC 与 WebFlux
使用同一份交易存储。改响应式装配时还要覆盖 [SampleReactiveConfiguration.java](src/main/java/io/ddd4j/sample/spring/SampleReactiveConfiguration.java)
，以实际启用的 Web 模式发请求。

七个商品交易路由均返回 `Mono<ResponseEntity<JsonNode>>`。MVC 与 WebFlux 在订阅时使用 Reactor 的 `boundedElastic` 线程执行同步
JDBC 操作。直接调用控制器的 Java 代码应订阅返回值。

## 按改动定位源码

| 源码入口                                                                                             | 维护时关注的行为                                                                                                     |
|------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------|
| [CatalogTradeController](src/main/java/io/ddd4j/sample/spring/CatalogTradeController.java)           | 从 MVC/WebFlux 共用的控制器追到返回的 Mono。排查事务未开始时先确认实际发生了订阅，再看同步 JDBC 工作在哪个线程执行。 |
| [SampleReactiveConfiguration](src/main/java/io/ddd4j/sample/spring/SampleReactiveConfiguration.java) | 只有响应式模式异常时，核对该模式的装配与请求上下文。两种模式用同一笔商品和订单比较。                                 |

## 排查顺序

核对实际启用的 profile、Web 模式和请求订阅。避免在构建返回值时提前执行同步存储操作。

## 已有行为用例

| 要核对的行为                                 | 对应用例                                                                                                                                                                                                                                                                        |
|----------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Servlet 与响应式两种启动模式的交易 HTTP 契约 | [SpringOrderHttpTest](src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java) · `mvc`、`webflux`                                                                                                                                                                         |
| 所有交易路由的响应式返回类型                 | [CatalogTradeReactiveContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/CatalogTradeReactiveContractTest.java) · `allTradeRoutesReturnMonoOfResponseEntity` |

## 从实际入口验收

框架启动参数见 [Spring 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```

探针会写入测试商品和订单。模块回归见 [SpringOrderHttpTest](src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-spring -am verify
```
