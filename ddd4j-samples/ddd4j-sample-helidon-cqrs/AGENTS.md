# ddd4j-sample-helidon-cqrs

**服务器、资源和命令总线是三次不同的装配。** 执行器由 `HelidonCqrsJaxRsApplication` 绑定，资源接收 `CatalogCqrs`
。若添加命令后没有被分派，直接查构造参数和共享执行器支持的类型。

## 选择生产或测试入口

[HelidonCqrsApplication](src/main/java/io/ddd4j/sample/helidon/cqrs/HelidonCqrsApplication.java) 读取 `server.port`，默认
8080。`start(int)`
创建 [HelidonCqrsJaxRsApplication](src/main/java/io/ddd4j/sample/helidon/cqrs/HelidonCqrsJaxRsApplication.java)
，由它持有一个 [CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/cqrs/adapter/web/resource/CatalogTradeResource.java)
。同包的 `start(int, CatalogApi)` 允许传入连接隔离库的 API。两者最终都调用原生 `Server.builder().addApplication(...)`
。启动异常时清理已建服务器，测试结束须配对 `server.stop()`。

```mermaid
flowchart TD
    A["getSingletons 返回订单资源"] --> B["CatalogCqrsResource 的继承路由"] --> C["DefaultCommandBus 与显式执行器"] --> D["CatalogService 调用 JPA"]
    B --> E["显式重建"] --> F["资源实例内的 CatalogOrderView"]
    B --> G["GET 只读快照"] --> F
```

`getClasses()` 注册异常映射器。要找业务对象应进入 `getSingletons()`。JAX-RS 应用装配时把 `CatalogCqrs.executor(api)`
作为唯一列表元素传给 [DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
，再与同一个 API
组成 [CatalogCqrs](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java)
。CDI 可以观察提交后的事件，命令目标则由上述列表确定。

## 一笔订单的恢复演练

1. 以专用 MySQL 启动，所有请求带相同 `X-Tenant-Id`，使用 `/orders/catalog` 前缀。创建单价 1250 分的规格，下单两件。商品可直接读取，订单尚无快照。
2. 带 `Idempotency-Key` 两次支付 2500
   分。[JpaTradeSession](../ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/JpaTradeSession.java)
   独立完成事务，[HelidonCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/helidon/cqrs/HelidonCatalogCqrsHttpTest.java)
   中 `TradeEventObserver.PAID` 应只记录一次本租户的确认。
3. 调用 `POST /orders/catalog/projections/orders/T001`，再 GET `/orders/catalog/orders/T001`。同时检查 `CONFIRMED`、实付
   2500 分、首行成交单价 1250 分，避免只验证 HTTP 状态。
4. 停止后用同库新建服务器。首次 GET 返回 404，手工重建后上述三个字段恢复。若重建也返回 404，比较租户、单号与注入的
   API。若根路径不存在，检查 JAX-RS 实例集合。

## 改动放在哪里

更改服务器端口和失败清理留在启动类。调整根路径进入交易资源。改变投影入口或金额解析时追到 [CatalogCqrsResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogCqrsResource.java)
与共享父资源。不要为每个请求创建一份新的视图。

## 在本模块验证

验收要跨两次服务器生命周期，同一数据库、同一租户和新的视图实例缺一不可。

| 观察结果                   | 代码中的断言                                                                                                                                                 |
|----------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后重建已支付订单的快照 | [HelidonCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/helidon/cqrs/HelidonCatalogCqrsHttpTest.java) · `nativeServerRebuildsPaymentSnapshotAfterRestart` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-helidon-cqrs
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.helidon.cqrs.HelidonCqrsApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```
