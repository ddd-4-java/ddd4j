# ddd4j-sample-javalin-cqrs

## Javalin 启动时显式固定执行器和投影实例

[JavalinCqrsApplication.startCatalog](src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java) 构造事件发布器和交易
API，用 `JavalinCommandBus.create(List.of(CatalogCqrs.executor(api)))`
建立命令映射，再把组好的 [CatalogCqrs](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
交给路由注册。这里注册的是启动时的明确集合，新增一个类本身不会让命令可分派。

[JavalinCqrsApplication.catalogRoutes](src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java)
把写、读和重建分别接到上述同一实例。重启后业务状态依然来自原数据库，内存快照需要重新构建。追查差异时区分 HTTP
路由缺失、命令未匹配和存在业务记录但尚无快照。

命令经 `JavalinCommandBus` 派发。新订单第一次 GET 返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
后读取快照。支付提交后，旧投影仍显示上次状态，显式重建才反映已支付。用同一库重启，再重建一次，比较租户、金额与明细。

## 按改动定位源码

| 源码入口                                                                                         | 维护时关注的行为                                                                                                         |
|--------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------|
| [JavalinCqrsApplication](src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java) | 在 startCatalog 中建立事件发布器、显式注册执行器并创建 JavalinCommandBus。catalogRoutes 将写、读及重建操作注册到服务器。 |

## 排查顺序

若创建订单后读取 404，检查服务是否收到显式投影请求。若命令从未执行则先查构造总线时传入的执行器列表。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                     |
|----------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后重建已支付订单的快照 | [JavalinCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/javalin/cqrs/JavalinCatalogCqrsHttpTest.java) · `nativeServerRebuildsPaymentSnapshotAfterRestart` |

## 从实际入口验收

框架启动参数见 [Javalin 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [JavalinCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/javalin/cqrs/JavalinCatalogCqrsHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-javalin-cqrs -am verify
```
