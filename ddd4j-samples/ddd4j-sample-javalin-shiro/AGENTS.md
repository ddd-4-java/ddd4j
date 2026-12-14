# ddd4j-sample-javalin-shiro

## Guice 组装后端，Servlet 过滤器还原 Shiro 会话

[AuthModule](src/main/java/io/ddd4j/sample/javalin/shiro/config/AuthModule.java) 向当前 Injector 提供 RBAC
与安全组件。[NativeAuthLifecycle](src/main/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycle.java) 的 Servlet
过滤器根据请求选出会话，绑定 Shiro 原生 Subject 和核心主体，完成请求后恢复先前的
ThreadContext。[JavalinShiroApplication](src/main/java/io/ddd4j/sample/javalin/shiro/JavalinShiroApplication.java) 再以
`authenticateOrder` 控制哪些交易路由可以执行。本样例用 `ddd4j-token` 携带登录凭据。

[AuthenticationController](src/main/java/io/ddd4j/sample/javalin/shiro/rbac/controller/AuthenticationController.java)
提供登录及相关身份操作，交易写入则委托共享 API。若登录返回成功而读取权限不正确，需核对两次请求落到同一后端、使用相同会话，再查业务路由所要求的权限。

交易接入位置见 [JavalinShiroApplication](src/main/java/io/ddd4j/sample/javalin/shiro/JavalinShiroApplication.java) → [CatalogEndpoints](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `ddd4j-token: <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                            | 维护时关注的行为                                                                     |
|-----------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------|
| [JavalinShiroApplication](src/main/java/io/ddd4j/sample/javalin/shiro/JavalinShiroApplication.java) | 从应用建立的 Guice 与 Javalin 组件追踪交易端点和认证路由。                           |
| [NativeAuthLifecycle](src/main/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycle.java)         | 核对 Servlet 请求内绑定的 Shiro 主体和应用退出时恢复的资源，区分请求级与实例级清理。 |
| [AuthModule](src/main/java/io/ddd4j/sample/javalin/shiro/config/AuthModule.java)                    | 根据 Guice 实际绑定定位用户、角色和权限服务，避免在路由内创建第二套安全组件。        |

## 排查顺序

登录成功后没有访问权时，比较登录使用的后端与交易请求读取的主体，再检查实际命中的权限。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                |
|--------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------|
| 交易权限拒绝时沿用订单错误体   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/shiro/NativeAuthHttpTest.java) · `orderAuthorizationDenialsUseTheOrderEnvelope`              |
| 主体提供器抛错后恢复调用方绑定 | [NativeAuthLifecycleTest](src/test/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycleTest.java) · `restoresCallerBindingsWhenSubjectProviderThrows` |

## 从实际入口验收

框架启动参数见 [Javalin 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

向 `POST /auth/login` 提交 JSON 字段 `loginId`、`password`，从响应的 `token` 取值。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="$LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header ddd4j-token --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/shiro/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-javalin-shiro -am verify
```
