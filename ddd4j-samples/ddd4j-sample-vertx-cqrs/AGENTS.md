# ddd4j-sample-vertx-cqrs

## Vert.x Router 把同一个 CQRS 对象交给三种请求

[VertxCqrsApplication](src/main/java/io/ddd4j/sample/vertx/cqrs/VertxCqrsApplication.java) 用当前 Vert.x 实例和
`CatalogCqrs.executor(api)`
调用 [VertxCommandBus.create](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/command/VertxCommandBus.java)
，将形成的总线和 API
放进 [CatalogCqrs](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
，路由闭包沿用同一实例。命令提交由总线分派。查询使用快照。重建读取已写入的订单生成快照。

因此重启后应连接原数据库再显式重建，不能以一个新的 HTTP 进程仍返回旧快照为前提。端点执行完之前，Vert.x 的 future、HTTP
应答与同步命令返回各有一次完成时机。

命令经容器注入的 `CommandBus` 派发。新订单第一次 GET 返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
后读取快照。支付提交后，旧投影仍显示上次状态，显式重建才反映已支付。用同一库重启，再重建一次，比较租户、金额与明细。

## 按改动定位源码

| 源码入口                                                                                   | 维护时关注的行为                                                                                |
|--------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------|
| [VertxCqrsApplication](src/main/java/io/ddd4j/sample/vertx/cqrs/VertxCqrsApplication.java) | 在同一启动入口找到 VertxCommandBus、共享执行器和投影路由，记录绑定到服务器的 CatalogCqrs 实例。 |

## 排查顺序

写入和重建使用同一租户、订单号与数据库。排查启动或关闭异常时同时追踪 HTTP 服务与 Vert.x 实例的所有权。

## 已有行为用例

| 要核对的行为                           | 对应用例                                                                                                                                                                   |
|----------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生总线发布已提交支付、重启后重建投影 | [VertxCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/vertx/cqrs/VertxCatalogCqrsHttpTest.java) · `nativeBusPublishesCommittedPaymentAndProjectionRebuildsAfterRestart` |

## 从实际入口验收

框架启动参数见 [Vert.x 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [VertxCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/vertx/cqrs/VertxCatalogCqrsHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-vertx-cqrs -am verify
```
