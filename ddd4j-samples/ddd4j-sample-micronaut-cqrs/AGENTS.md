# ddd4j-sample-micronaut-cqrs

## 执行器的构造参数决定写入的数据源

[CatalogCommandExecutor](src/main/java/io/ddd4j/sample/micronaut/cqrs/CatalogCommandExecutor.java) 从 `catalog.jdbc.url`
等 Micronaut
配置取得连接，再把容器发布器交给 [CatalogRuntime.start](../ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java)
。控制器 [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/cqrs/CatalogTradeController.java) 把该执行器拥有的
API
与注入的命令总线组合成 [CatalogCqrs](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
。这使写请求和随后的重建请求能访问相同的交易状态。

排查快照滞后时，先确认执行器收到命令、业务库提交了状态，再核对重建使用的租户和单号，最后查看快照。容器发现执行器和控制器持有已重建快照，发生于不同时间。

命令经容器注入的 `CommandBus` 派发。新订单第一次 GET 返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
后读取快照。支付提交后，旧投影仍显示上次状态，显式重建才反映已支付。用同一库重启，再重建一次，比较租户、金额与明细。

## 按改动定位源码

| 源码入口                                                                                           | 维护时关注的行为                                                 |
|----------------------------------------------------------------------------------------------------|------------------------------------------------------------------|
| [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/cqrs/CatalogTradeController.java) | 从 Micronaut 控制器区分写命令、投影重建和快照查询三条路由。      |
| [CatalogCommandExecutor](src/main/java/io/ddd4j/sample/micronaut/cqrs/CatalogCommandExecutor.java) | 检查容器构造执行器时使用的 JDBC 参数、支持的命令与具体执行入口。 |

## 排查顺序

若启动成功但命令未落库，先定位注册的执行器与数据源。重建后仍是旧状态再沿查询视图继续查。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                                        |
|------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 支付提交后从四表重建重新打开的视图 | [MicronautCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/micronaut/cqrs/MicronautCatalogCqrsHttpTest.java) · `nativeBusCommitsPaymentAndReopenedViewRebuildsFromFourTables` |

## 从实际入口验收

框架启动参数见 [Micronaut 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [MicronautCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/micronaut/cqrs/MicronautCatalogCqrsHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-micronaut-cqrs -am verify
```
