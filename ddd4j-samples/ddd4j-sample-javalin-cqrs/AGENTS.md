# ddd4j-sample-javalin-cqrs

**当前 `main` 直接进入 [JavalinCqrsApplication](src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java)
的 `startCatalog`。** 第一个命令行参数控制端口，缺省或解析失败使用 7001。商品交易需要专用 MySQL，缺少 URL 不会自动运行内存交易。

[CatalogTradeRoutes](src/main/java/io/ddd4j/sample/javalin/cqrs/adapter/web/route/CatalogTradeRoutes.java)
集中绑定订单路径与交易入口。启动类持有运行时、连接和命令总线，投影路由与写路由共享同一交易入口。

## 总线由启动代码组装

`startCatalog` 接收端口、创建 API 的函数和 Guava `EventBus`。生产入口传 `CatalogRuntime::start`。测试可换用指向容器 MySQL
的函数，并在同一条事件总线上收集支付通知。

```java
CatalogApi api = initialize.apply(new GuiceDomainEventPublisher(events));
CatalogCqrs catalog = new CatalogCqrs(api,
        JavalinCommandBus.create(List.of(CatalogCqrs.executor(api))));
```

[JavalinCommandBus](../../ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/command/javalin/JavalinCommandBus.java)
来自 Guice
运行时。这里明确传入执行器列表。新增命令要让 [CatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java)
声明并处理它。Guava 事件总线用于提交后通知，命令分派则由前面的 `create` 完成。

## 从 CatalogTradeRoutes.register 选一条路径跟踪

```mermaid
flowchart TD
    A["CatalogTradeRoutes.register 持有同一 CatalogCqrs"] --> B["POST orders/{code}"] --> C["JavalinCommandBus 分派"] --> D["MybatisPlusTradeSession 写主行和明细"]
    A --> E["POST projections/orders/{code}"] --> F["读取成交快照并替换视图"]
    A --> G["GET orders/{code}"] --> H["仅查视图"]
```

路由统一以 `/orders/catalog` 开头。请求头传 `X-Tenant-Id`，支付另带 `Idempotency-Key`
。交易通过 [MybatisPlusTradeSession](../ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java)
管理会话。`catalog.project` 和 `catalog.order`
必须捕获同一个 [CatalogCqrs](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java)
，按请求重建对象会导致每次查询都得到空视图。

[JavalinCatalogRoutes](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/javalin/JavalinCatalogRoutes.java)
负责普通交易与管理接口，宿主另注册 `POST /orders/catalog/projections/orders/{code}`。两种订单查询采用不同数据来源。
`GET /orders/catalog/orders?state=AWAITING_PAYMENT&page=1&size=10` 由 `CatalogCqrs.pageOrders` 委托给 `CatalogApi`
查询业务库。`GET /orders/catalog/orders/{code}` 查显式投影，写完订单后要推进投影才能看到新快照。用商品改价验证时，
`PUT /orders/catalog/goods/{code}/skus/prices` 接收 `{"prices":{"S1":1800}}`，已下单的历史金额不得随 SKU 当前价变化。

## 怎样区分启动失败和投影缺失

- [JavalinCqrsJdbcUrlContractTest](src/test/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsJdbcUrlContractTest.java)
  逐项验证缺失、空白、不换行空格及非 MySQL URL。监听失败时会尝试停止 Javalin，并保留首次异常。
- 服务可用时，先查商品确认主库可读。新订单尚未投影时 GET 应为 404。随后确认付款两次、观察一次事件，显式重建后记录完整快照。
- 停止实例并以同一数据库重新启动。第一次 GET 仍应为 404，使用原租户和单号重建，结果应等于关停前的已支付快照。

## 在本模块验证

[JavalinCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/javalin/cqrs/JavalinCatalogCqrsHttpTest.java) 对比真实
Javalin 重启前后的数据。运行探针时只给出服务器根地址，不要再拼一次 `/orders/catalog`。

| 观察结果                   | 代码中的断言                                                                                                                                                 |
|----------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后重建已支付订单的快照 | [JavalinCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/javalin/cqrs/JavalinCatalogCqrsHttpTest.java) · `nativeServerRebuildsPaymentSnapshotAfterRestart` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-javalin-cqrs
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.javalin.cqrs.JavalinCqrsApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```
