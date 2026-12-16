# ddd4j-sample-vertx

**这里演示如何把 HTTP 请求接到
R2DBC，并在停机时等已接收的交易结束。** [VertxOrderApplication](src/main/java/io/ddd4j/sample/vertx/VertxOrderApplication.java)
的 `start(port)`
使用 [ReactiveCatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)
。主程序默认绑定 `127.0.0.1:8084`，可通过 `-Dsample.port` 覆盖。测试使用端口 0 后应读取 `port()`。

## 找到真正发起订阅的地方

[VertxOrderRoutes](src/main/java/io/ddd4j/sample/vertx/adapter/web/route/VertxOrderRoutes.java) 安装 `BodyHandler` 与
Web 生命周期，再注册交易路由。默认应用传入 `AuthenticationMode.DISABLED`。健康检查和发放凭据的入口与交易处理分开。
`POST /api/auth/tokens/:userId` 所用的工作线程逻辑不能移入交易链。

```mermaid
sequenceDiagram
    participant H as Vert.x 路由
    participant L as 应用准入
    participant R as ReactiveCatalogApi
    participant D as R2DBC 事务
    H->>L: track 提交请求
    alt 已经开始关闭
        L-->>H: 503
    else 允许执行
        L->>R: 调用并通过 toFuture 订阅
        R->>D: 同一连接读写
        D-->>R: 提交或回滚
        R-->>H: 在原上下文写 Reply 或交给 fail
        L->>L: 移除已结束的操作
    end
```

`POST /api/orders/:code/payment` 使用 `code`
取得订单号，向 [ReactiveCatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogEndpoints.java)
传递幂等键、租户、单号和正文。[R2dbcTradeSession](../ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)
管理数据库连接。路由用下面的表达式衔接两个异步接口。

```java
Future.fromCompletionStage(call.get().toFuture(), Vertx.currentContext())
```

`toFuture` 发起订阅，`fromCompletionStage` 把后续处理交回当前上下文。成功后取 `Reply` 的状态与正文，失败交给 `ctx.fail`
。不要在事件循环内等待 `join`、调用 `block` 或给数据库再套一层阻塞执行器。

## 断连和关停各自意味着什么

- `track` 在同步保护下管理 `accepted`，关闭开始后拒绝新任务。测试若使用未提供应用生命周期的路由重载，就没有覆盖这层准入。
-
客户端重置连接不自动取消已经准入的写入。要核对最终结果，应在同租户重新读订单。事务内显式取消订阅的回滚见 [R2dbcCatalogTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java)。
- `close` 保存并复用关闭结果，等已接收任务完成后再释放 HTTP 服务、Runtime 与 Vert.x。监听失败也走清理流程，不能破坏仍在线的实例。

## 在本模块验证

[VertxBasicMainTest](src/test/java/io/ddd4j/sample/vertx/VertxBasicMainTest.java) 的
`closeWaitsForAdmittedBusinessAfterTheClientResets` 和 `failedListenReturnsTheErrorAndLeavesTheLiveAppAvailable`
覆盖断连和监听失败。[VertxOrderRoutesTest](src/test/java/io/ddd4j/sample/vertx/VertxOrderRoutesTest.java)
单独核对真实路由与认证模式参数。

| 观察结果             | 代码中的断言                                                                                                                   |
|----------------------|--------------------------------------------------------------------------------------------------------------------------------|
| 默认应用允许匿名订单 | [VertxBasicMainTest](src/test/java/io/ddd4j/sample/vertx/VertxBasicMainTest.java) · `defaultApplicationAcceptsAnonymousOrders` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-vertx
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.vertx.VertxOrderApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```
