# ddd4j-sample-vertx-shiro

**这里的 `ShiroRequestScope` 只在执行身份检查的工作线程内生效。**
允许访问交易后返回[响应式订单模块](../ddd4j-sample-infrastructure-r2dbc/AGENTS.md)的发布者。将 Shiro
的线程绑定延长到网络响应完成，可能让下一个任务读到前一个用户的身份。

[CatalogTradeRoutes](src/main/java/io/ddd4j/sample/vertx/shiro/adapter/web/route/CatalogTradeRoutes.java)
只登记交易路由并传递请求参数。登录、权限检查和请求结束后的身份清理由当前宿主负责。

## 启动与会话传递

[VertxShiroApplication](src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java) 默认监听 `127.0.0.1:8087`
，可用 `-Dsample.port` 覆盖。`start`
装配 [ReactiveCatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)
、Runtime、[ShiroSession](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/ShiroSession.java)
和主体提供器。`POST /auth/login` 接收 JSON 中的 `username`、`password`。响应顶层的 `token` 是 `LOGIN_TOKEN`，用
`Authorization: Bearer <会话ID>` 进入后续请求。

```mermaid
flowchart TD
    A["RoutingContext 提取请求与操作名"] --> B["executeBlocking 中建立原生作用域"] --> C["校验核心主体与 Shiro 权限"] --> D["创建交易 Mono 并退出作用域"] --> E["compose 订阅并返回 Vert.x Future"] --> F["写回 Reply"]
    C -->|未登录或无权限| G["401 或 403，不启动交易"]
    E -->|连接已关闭| H["完成任务清理，跳过回写"]
```

## 从权限判断跟到付款

1. `execute` 在工作线程中打开
   `WebContextScope`。[ShiroRequestScope](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/ShiroRequestScope.java)
   保存原先的 Subject 与 SecurityManager，使用 `auth.manager()` 和请求中的会话 ID 构造本次 Subject。当前线程上的原生主体必须对应框架读取的用户。
2. 路由指定操作名。`catalog-goods` 与 `catalog-order` 检查 `order:read`，`catalog-cancelOrder` 使用 `order:cancel`
   ，其他交易写入使用 `order:write`。`alice` 具备读写权限。框架放行后还对比 `SecurityUtils.getSubject().isPermitted`
   ，两套结果不一致属于绑定问题。
3. `POST /orders/catalog/orders/:code/payment` 将幂等键、`X-Tenant-Id`
   、路径编号和正文交给 [ReactiveCatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogEndpoints.java)。
   `ShiroRequestScope.close` 分别恢复仍归本次作用域持有的两个绑定。工作线程退出后，`authenticated.compose` 通过 `toFuture`
   发起订阅，由 [R2dbcTradeSession](../ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)
   处理锁单、提交或回滚。
4. `POST /auth/logout` 撤销当前会话。用原凭据再次读取应失败，再换另一个登录身份，检查没有跨请求残留。

## 哪种失败需要等到关停后再检查

`inFlight` 保存包含数据库执行的完整任务。客户端提前关闭连接时，`onComplete` 仍移除任务并报告清理结果。`close` 开始后新请求返回
503，服务器停止并等待已进入的任务，随后释放原生后端、主体注册与运行时。若监听失败，不应影响已运行实例的原生管理器。

## 在本模块验证

[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/vertx/shiro/NativeAuthOwnershipTest.java) 的
`restoresWorkerBindingsAndPreservesLaterOwners`
检查线程复用与后续接管。[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/shiro/NativeAuthHttpTest.java) 通过
`disconnectWaitsForActualWorkerCompletionAndCloseDrainsIt` 以及 `failedListenRestoresRunningApplicationOwner` 验证收尾。

| 观察结果                             | 代码中的断言                                                                                                                                     |
|--------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/shiro/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure` |
| 恢复原注册项，同时保留后来接管的实例 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/vertx/shiro/NativeAuthOwnershipTest.java) · `restoresPreviousAndPreservesReplacement`    |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-vertx-shiro
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.vertx.shiro.VertxShiroApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
