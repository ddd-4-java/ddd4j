# ddd4j-sample-javalin-satoken

## 同时存在的 Guice 后端、Servlet 请求和 Javalin 路由

[AuthModule](src/main/java/io/ddd4j/sample/javalin/satoken/config/AuthModule.java)
为样例提供身份与权限组件，[NativeAuthLifecycle](src/main/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycle.java)
配置 `ddd4j-token`，在 Servlet 过滤期间绑定 Sa-Token
请求模型和核心主体。[JavalinSaTokenApplication](src/main/java/io/ddd4j/sample/javalin/satoken/JavalinSaTokenApplication.java)
注册路由前置 `authenticateOrder`，放行后才把租户及付款输入传给共享交易。凭据来自登录端点，交易租户仍由请求头提供。

Servlet 过滤结束应恢复上一份请求现场，应用关闭时才撤销本实例安装的 provider 及共享组件。若每个请求都撤销应用级组件，下一次合法登录也会受影响。

交易接入位置见 [JavalinSaTokenApplication](src/main/java/io/ddd4j/sample/javalin/satoken/JavalinSaTokenApplication.java) → [CatalogEndpoints](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `ddd4j-token: <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                                  | 维护时关注的行为                                                                                            |
|-----------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------|
| [JavalinSaTokenApplication](src/main/java/io/ddd4j/sample/javalin/satoken/JavalinSaTokenApplication.java) | 先确认交易路由、登录路由和安全组件挂到了同一 Javalin 实例。                                                 |
| [NativeAuthLifecycle](src/main/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycle.java)             | Servlet Filter 绑定 Sa-Token 的请求模型，生命周期对象还负责资源注册和恢复。查串请求时保留过滤链的退出路径。 |
| [AuthModule](src/main/java/io/ddd4j/sample/javalin/satoken/config/AuthModule.java)                        | 从 Guice 装配查实际注入的身份和权限组件，再追到交易路由所用的认证对象。                                     |

## 排查顺序

本入口的凭据名称按本地 SaTokenConfig 读取。请求污染与容器关闭污染分别从 filter 和 close 两个入口定位。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                  |
|--------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| 交易权限拒绝时沿用订单错误体   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/satoken/NativeAuthHttpTest.java) · `orderAuthorizationDenialsUseTheOrderEnvelope`              |
| 主体提供器抛错后恢复调用方绑定 | [NativeAuthLifecycleTest](src/test/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycleTest.java) · `restoresCallerBindingsWhenSubjectProviderThrows` |

## 从实际入口验收

框架启动参数见 [Javalin 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

向 `POST /auth/login` 提交 JSON 字段 `username`、`password`，从响应的 `token` 取值。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="$LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header ddd4j-token --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/satoken/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-javalin-satoken -am verify
```
