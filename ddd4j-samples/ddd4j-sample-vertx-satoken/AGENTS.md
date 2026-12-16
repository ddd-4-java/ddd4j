# ddd4j-sample-vertx-satoken

**要看明白这里的并发边界，先把工作线程上的授权与稍后订阅的数据库操作拆开读。** [VertxSaTokenApplication](src/main/java/io/ddd4j/sample/vertx/satoken/VertxSaTokenApplication.java)
通过 `sample.port` 指定端口，默认 `127.0.0.1:8086`。启动时建立
Runtime、[SaTokenSession](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/SaTokenSession.java)
和主体注册，再开始监听。

[CatalogTradeRoutes](src/main/java/io/ddd4j/sample/vertx/satoken/adapter/web/route/CatalogTradeRoutes.java)
只登记交易路由并传递请求参数。登录、权限检查和请求结束后的身份清理由当前宿主负责。

## 发起一笔带身份的支付

`POST /auth/login` 接收带 `username` 与 `password` 的 JSON。取顶层 `token` 赋给 `LOGIN_TOKEN`，后续通过
`Authorization: Bearer <令牌>` 传入。`alice`
具有读写权限。请求由 [ReactiveCatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogEndpoints.java)
约定，交易路径前缀为 `/orders/catalog`，传入 `X-Tenant-Id`，付款再带 `Idempotency-Key` 和整型 `paidAmountCent`。

```mermaid
sequenceDiagram
    participant R as Router
    participant W as 认证工作线程
    participant C as compose
    participant D as R2DBC
    R->>W: executeBlocking 进入 WebContextScope 和 NativeScope
    W->>W: 解析主体并核对原生权限
    alt 登录、注销或拒绝
        W-->>C: 直接结果或错误
    else 允许交易
        W-->>C: 构造 Mono 并恢复工作线程
        C->>D: toFuture 发起订阅
        D-->>C: 事务结果
    end
    C-->>R: 完成跟踪并写回尚未关闭的响应
```

## 为什么 Web 认证开关关闭了仍会拒绝请求

Web 适配先建立请求上下文。实际认证由 `execute`
内部处理。[NativeScope](src/main/java/io/ddd4j/sample/vertx/satoken/NativeScope.java)
通过 [SaHttpContext](src/main/java/io/ddd4j/sample/vertx/satoken/SaHttpContext.java) 把 `RoutingContext` 适配成 Sa-Token
的请求、响应和存储，绑定本次主体。`catalog-goods` 和 `catalog-order` 需要 `order:read`，`catalog-cancelOrder` 需要
`order:cancel`，其余交易写入要求 `order:write`。

通过主体判断后还会对比 `StpUtil.hasPermission`
。如果两边结论不一致，检查本次模型与权限桥。不要在控制器跳过权限检查。工作段返回 [ReactiveCatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)
产生的发布者，`finally` 对照原生和框架绑定是否已经恢复，`authenticated.compose` 才把结果接到 Vert.x
Future。[响应式仓储](../ddd4j-sample-infrastructure-r2dbc/AGENTS.md)
的事务由 [R2dbcTradeSession](../ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)
完成，不需要阻塞等待。

## 断开客户端后从哪里确认结束

`inFlight` 跟踪组合后的任务。响应已经关闭时跳过回写，任务仍要清理。带 `X-Request-Id`
可以把完成观察与原请求对应。关闭过程拒绝新请求，等待已接收工作结束，再释放身份后端、主体注册、Runtime 与 Vert.x。
`POST /auth/logout` 只注销当前会话。

## 在本模块验证

[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/satoken/NativeAuthHttpTest.java) 的
`disconnectWaitsForActualWorkerCompletionAndCloseDrainsIt` 和 `failedListenRestoresRunningApplicationOwner`
区分断连和启动失败。[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/vertx/satoken/NativeAuthOwnershipTest.java)
检查原生存储借用、嵌套作用域及注册失败恢复。

| 观察结果                           | 代码中的断言                                                                                                                                              |
|------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/satoken/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure`        |
| 嵌套工作线程作用域恢复原请求       | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/vertx/satoken/NativeAuthOwnershipTest.java) · `nestedWorkerScopesRestoreTheExactEnclosingRequest` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-vertx-satoken
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.vertx.satoken.VertxSaTokenApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
