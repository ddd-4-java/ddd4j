# ddd4j-sample-javalin

## 两组商品路由在启动时分流

[JavalinSample](src/main/java/io/ddd4j/sample/javalin/JavalinSample.java)
的启动重载决定是否同时开放独立商品演示，交易路由交给 [CatalogTradeRoutes](src/main/java/io/ddd4j/sample/javalin/CatalogTradeRoutes.java)
。后者从 Javalin Context
提取路径、租户头和正文，调用共享 [CatalogEndpoints](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java)
，并将其 Reply
写回。这条路径的交易数据来自 [CatalogRuntime.start](../ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java)
组装的仓储。

独立商品路由使用本样例自己的 [InMemoryGoodsRepository](src/main/java/io/ddd4j/sample/javalin/goods/infrastructure/InMemoryGoodsRepository.java)
。查不到订单商品时先核对访问的是哪组路由，避免拿内存商品列表解释 JDBC 中的记录。两种入口可在同一进程中，数据来源与职责仍各自独立。

提交 `POST /api/orders/{orderNo}` 后，从 `GET /api/orders/{orderNo}` 读取已保存的明细。两件单价 1250 分的商品应得到 2500
分总额。用另一租户查询同一订单号应得到 404。改成交价算法进入共享领域与应用模块，HTTP 层保留租户及入参映射。

## 按改动定位源码

| 源码入口                                                                            | 维护时关注的行为                                                                              |
|-------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------|
| [JavalinSample](src/main/java/io/ddd4j/sample/javalin/JavalinSample.java)           | 从启动入口定位实际启用的交易路由和所使用的 CatalogEndpoints，区分独立商品示例与共享订单交易。 |
| [CatalogTradeRoutes](src/main/java/io/ddd4j/sample/javalin/CatalogTradeRoutes.java) | 沿 Javalin 的路径参数、租户头和请求体追到共享调用，再观察写回原生 Context 的状态和正文。      |

## 排查顺序

路由存在但订单编号或金额错误时，先核对传给共享接口的参数与 Reply，再判断应改适配还是共享交易。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                       |
|----------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后仍能取回匿名入口写入的订单 | [JavalinEntryContractTest](src/test/java/io/ddd4j/sample/javalin/JavalinEntryContractTest.java) · `anonymousEntryPersistsOrdersAcrossRestarts` |

## 从实际入口验收

框架启动参数见 [Javalin 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```

探针会写入测试商品和订单。模块回归见 [JavalinEntryContractTest](src/test/java/io/ddd4j/sample/javalin/JavalinEntryContractTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-javalin -am verify
```
