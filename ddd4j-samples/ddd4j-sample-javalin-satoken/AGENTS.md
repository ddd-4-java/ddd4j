# ddd4j-sample-javalin-satoken

**交易路由必须同时拿到有效的 Sa-Token 请求模型和 Guice
装配的权限服务。** [JavalinSaTokenApplication](src/main/java/io/ddd4j/sample/javalin/satoken/JavalinSaTokenApplication.java)
的默认端口为 8085，可用 `-Dsample.port` 覆盖。`start`
通过 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java) 打开
MyBatis-Plus 交易入口，认证与订单使用各自的资源。

[CatalogTradeRoutes](src/main/java/io/ddd4j/sample/javalin/satoken/adapter/web/route/CatalogTradeRoutes.java)
只登记交易路由并传递请求参数。登录、权限检查和请求结束后的身份清理由当前宿主负责。

## 登录凭据从哪里来

[AuthModule](src/main/java/io/ddd4j/sample/javalin/satoken/config/AuthModule.java) 把主体与 RBAC 服务装进
Injector，[RbacConfig](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java) 初始化演示数据。向
`POST /auth/login` 发送含 `username`、`password` 的
JSON。[AuthenticationController](src/main/java/io/ddd4j/sample/javalin/satoken/adapter/web/controller/AuthenticationController.java)
用 `R.ok(data)` 包装响应。直接读取 HTTP 正文时取 `data.token`，测试客户端先解开 `data` 才取 `token`。将令牌赋给
`LOGIN_TOKEN`，请求头名称为 `ddd4j-token`，值直接用令牌。先调用 `GET /auth/me`，再带 `X-Tenant-Id` 访问 `/orders/catalog`
。登录成功只证明身份可用。

## 三次拦截各做什么

```mermaid
flowchart TD
    A["Jetty Servlet Filter"] --> B["Sa-Token 请求模型与核心主体"] --> C["before 调用 authenticateOrder"] --> D["beforeMatched 调用 authorizeMatchedOrder"] --> E["共享交易路由"]
    C -->|未登录| F["401，停止路由"]
    D -->|权限不足| G["403，保留订单错误体"]
```

[NativeAuthLifecycle](src/main/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycle.java) 同时参与 Jetty 的 REQUEST
和 ASYNC 分派。在 `doFilter` 内建立本次请求、响应和存储模型并绑定框架主体。`authenticateOrder` 先检查 `/orders` 请求的登录态，
`authorizeMatchedOrder` 再按实际匹配模板判断。

| 匹配情况                                                                | 放行条件                    |
|-------------------------------------------------------------------------|-----------------------------|
| `/orders/catalog/` 下的 GET 和 `POST /orders/catalog/goods/query/batch` | 已登录                      |
| `/orders/catalog/orders/{orderNo}/cancel`                               | `order:cancel`              |
| 其他受保护的交易写入                                                    | `order:pay`，包括建档和下单 |

确认支付时还需传 `Idempotency-Key`
。允许后由 [CatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java)
和 [MybatisPlusTradeSession](../ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java)
处理同租户写入。独立 [GoodsResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/javalin/goods/GoodsResource.java)
的内存数据与交易表分开，不能在那边准备本次下单的 SKU。

## 请求退出与应用停止

请求退出时还原进入过滤器前的 Sa-Token 模型和框架作用域。应用停止时才关闭 Guice Runtime、主体提供器和本实例安装的 Sa-Token
组件。`POST /auth/logout` 只结束当前会话，不应导致其他请求的 DAO 失效。

## 验证只读账号的边界

`NativeAuthHttpTest.readerCanQueryButCannotMutateCatalog` 用 Sa-Token 登录得到原生令牌。带上 `ddd4j-token` 和
`X-Tenant-Id`，先请求 `GET /orders/catalog/goods?name=Book`，再将 `["BOOK"]` 发到
`POST /orders/catalog/goods/query/batch`。[JavalinCatalogRoutes](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/javalin/JavalinCatalogRoutes.java)
根据 HTTP 方法和匹配模板识别只读请求。只有该批量查询 POST 享受查询权限，`POST /orders/catalog/goods/BOOK/skus`、
`PUT /orders/catalog/goods/BOOK/skus/prices` 与 `DELETE /orders/catalog/goods/BOOK` 均需写权限。测试断言三个请求均返回
403，随后仍能读取原商品。

## 在本模块验证

[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/satoken/NativeAuthHttpTest.java) 的
`cancellationAuthorizationUsesMatchedRouteForBothSlashForms` 和 `clientCancellationStillClosesNativeWorkerScope`
检查尾斜杠与断连。[NativeSaTokenDaoOwnershipTest](src/test/java/io/ddd4j/sample/javalin/satoken/NativeSaTokenDaoOwnershipTest.java)
用 `callerDaoServesLoginAndSurvivesClosingTheApplication` 核验借用的 DAO 仍归调用方。

| 观察结果                       | 代码中的断言                                                                                                                                              |
|--------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| 交易权限拒绝时沿用订单错误体   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/satoken/NativeAuthHttpTest.java) · `orderAuthorizationDenialsUseTheOrderEnvelope`              |
| 主体提供器抛错后恢复调用方绑定 | [NativeAuthLifecycleTest](src/test/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycleTest.java) · `restoresCallerBindingsWhenSubjectProviderThrows` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-javalin-satoken
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.javalin.satoken.JavalinSaTokenApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="$LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header ddd4j-token --check-legacy-routes
```

## 管理路由使用当前角色

`NativeAuthLifecycle.authorizeMatchedOrder` 按 Javalin 已匹配的路径保护 `/rbac/admin/*`。未登录返回 401，普通用户返回
403。Sa-Token 通过 `SaTokenSubjectDataBridge` 查询本应用的 `RbacService`。在管理员会话有效期内撤销其角色，下一次管理请求也应返回
403。见 `NativeAuthHttpTest.adminRoutesRequireLiveAdministratorRole`。
