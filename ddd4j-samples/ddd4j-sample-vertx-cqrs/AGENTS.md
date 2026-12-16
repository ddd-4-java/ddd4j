# ddd4j-sample-vertx-cqrs

**这个样例有两种异步结果。** 命令返回发布者，订阅后才执行数据库操作。Vert.x 事件总线传递已提交的支付事实。订单 GET
读取的快照则由投影请求单独产生。

[CatalogTradeRoutes](src/main/java/io/ddd4j/sample/vertx/cqrs/adapter/web/route/CatalogTradeRoutes.java)
集中绑定订单路径与交易入口。启动类持有运行时、连接和命令总线，投影路由与写路由共享同一交易入口。

## 生产入口与测试入口共享 startCatalog

[VertxCqrsApplication](src/main/java/io/ddd4j/sample/vertx/cqrs/VertxCqrsApplication.java) 的 `main` 读取 `sample.port`
，默认绑定 `127.0.0.1:8085`。`startCatalog` 创建 Vert.x 和 `VertxDomainEventPublisher`，将发布器交给
`ReactiveCatalogRuntime.start(R2dbcTradeSession.open(), publisher)`。[ReactiveCatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)
优先读取 `CATALOG_R2DBC_URL`，缺省可用 MySQL JDBC
地址转换。初始化语句由 [R2dbcTradeSession](../ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)
在订阅链中串行执行。

```java
ReactiveCatalogApi catalog = api.cqrs(
        executor -> VertxCommandBus.create(vertx, List.of(executor)));
```

[VertxCommandBus](../../ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/command/VertxCommandBus.java)
接收 [ReactiveCatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/ReactiveCatalogCommands.java)
。必须把 `cqrs` 返回的对象交给 Router。原 API 仍是直接读取模式，不能在投影路由和订单 GET 之间混用两个对象。

## 从路由跟到订阅与投影

```mermaid
flowchart TD
    A["BodyHandler 收齐正文"] --> B["catalogRequest"] --> C["toFuture 订阅支付命令"] --> D["R2DBC 锁单并提交"] --> E["Vert.x Event Bus"]
    B --> F["project 显式读库"] --> G["ReactiveOrderView 按键排队"]
    B --> H["order 查询"] --> I["读取已发布的快照"]
    G --> I
```

- `POST /orders/catalog/orders/:code/payment` 提取幂等键、租户、路径参数和正文。`Future.fromCompletionStage`
  把结果带回当前上下文，成功时写回状态与正文，失败交给 `context.fail`。
- `POST /orders/catalog/projections/orders/:code`
  触发 [ReactiveOrderView](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/ReactiveOrderView.java)
  。同一租户和单号的重建等待上一轮完成，读取完整交易后才替换视图。已提交事件不会代替这次请求。
- 启动路径等待监听完成，失败时关闭新建 Vert.x。正常退出由 `CatalogServer.close` 释放实例。不要把启动时等待端口的同步写法放到
  HTTP 处理器里。

## 用两次进程生命周期验证

[VertxCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/vertx/cqrs/VertxCatalogCqrsHttpTest.java) 先订阅
`VertxDomainEventPublisher.ADDRESS`，筛选本租户支付事件。两次原键同额支付只应观察到一次变更。投影后检查金额，重新启动时第一次查询先返回
404，再重建即可取回支付快照。若收到事件但订单仍是旧状态，检查投影请求与 GET 是否共用同一实例。

## 在本模块验证

[VertxCqrsApplicationMainTest](src/test/java/io/ddd4j/sample/vertx/cqrs/VertxCqrsApplicationMainTest.java) 另行覆盖缺失、空白和非
MySQL 地址。使用 JDBC 回退路径排查时，先确认没有优先级更高的 R2DBC 地址。

| 观察结果                               | 代码中的断言                                                                                                                                                               |
|----------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生总线发布已提交支付、重启后重建投影 | [VertxCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/vertx/cqrs/VertxCatalogCqrsHttpTest.java) · `nativeBusPublishesCommittedPaymentAndProjectionRebuildsAfterRestart` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-vertx-cqrs
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.vertx.cqrs.VertxCqrsApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```
