# ddd4j-sample-vertx-satoken

## 从 RoutingContext 到一次原生授权

[VertxSaTokenApplication](src/main/java/io/ddd4j/sample/vertx/satoken/VertxSaTokenApplication.java) 收到交易请求后，建立框架
Web
作用域和 [NativeScope](src/main/java/io/ddd4j/sample/vertx/satoken/NativeScope.java)。[SaHttpContext](src/main/java/io/ddd4j/sample/vertx/satoken/SaHttpContext.java)
将 RoutingContext 的头、响应和存储映射给 Sa-Token。通过认证和权限检查后，处理器才把订单命令交给共享交易。原生上下文必须覆盖实际执行检查的工作段。

请求拒绝与共享业务失败都要结束 HTTP 应答并恢复本次绑定。改事件循环与工作线程的交接时，观察实际执行原生授权的线程，避免只在路由刚收到请求时绑定一次
token。

交易接入位置见 [VertxSaTokenApplication](src/main/java/io/ddd4j/sample/vertx/satoken/VertxSaTokenApplication.java) → [CatalogEndpoints](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                            | 维护时关注的行为                                                                 |
|-----------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| [VertxSaTokenApplication](src/main/java/io/ddd4j/sample/vertx/satoken/VertxSaTokenApplication.java) | 沿 Router 进入认证和业务处理，再确认何时结束响应。                               |
| [SaHttpContext](src/main/java/io/ddd4j/sample/vertx/satoken/SaHttpContext.java)                     | 检查 RoutingContext 到 Sa-Token 请求、响应和存储的映射是否与实际 HTTP 输入一致。 |
| [NativeScope](src/main/java/io/ddd4j/sample/vertx/satoken/NativeScope.java)                         | 请求退出时检查当前上下文恢复，覆盖授权拒绝和业务失败的出口。                     |

## 排查顺序

重点核对处理请求的线程以及本次请求实际绑定的上下文，再定位凭据或权限来源。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                  |
|------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/satoken/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure`        |
| 嵌套工作线程作用域恢复原请求       | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/vertx/satoken/NativeAuthOwnershipTest.java) · `nestedWorkerScopesRestoreTheExactEnclosingRequest` |

## 从实际入口验收

框架启动参数见 [Vert.x 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用写账号向 `POST /auth/login` 提交 JSON 字段 `username` 和 `password`。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/satoken/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-vertx-satoken -am verify
```
