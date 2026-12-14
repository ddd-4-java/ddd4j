# ddd4j-sample-vertx-shiro

## 同一工作段内绑定凭据、校验权限和调用交易

[VertxShiroApplication](src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java) 在处理请求的工作段里打开
`WebContextScope`，用 Authorization 与 [NativeAuth](src/main/java/io/ddd4j/sample/vertx/shiro/NativeAuth.java)
创建 [NativeScope](src/main/java/io/ddd4j/sample/vertx/shiro/NativeScope.java)，再用当前 Subject 判断权限。允许付款时才把
`Idempotency-Key`、租户、订单号和正文传给共享 `confirmPayment`。作用域关闭后，结果交回 Vert.x 写 HTTP 响应。

原生 Shiro Subject 与核心 provider 应在该段内指向同一用户，工作线程复用前必须恢复先前状态。领域拒绝付款和权限不足的响应来源不同，先确认是否进入共享交易调用，才能确定应改路由授权还是订单模型。

交易接入位置见 [VertxShiroApplication](src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java) → [CatalogEndpoints](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                      | 维护时关注的行为                                                     |
|-----------------------------------------------------------------------------------------------|----------------------------------------------------------------------|
| [VertxShiroApplication](src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java) | 从路由匹配追到原生凭据读取和订单操作，保留匹配的方法与请求路径。     |
| [NativeAuth](src/main/java/io/ddd4j/sample/vertx/shiro/NativeAuth.java)                       | 核对登录、权限和会话失效使用的后端实例。                             |
| [NativeScope](src/main/java/io/ddd4j/sample/vertx/shiro/NativeScope.java)                     | 从绑定当前 Shiro 主体追到关闭作用域，关注 handler 异常退出后的状态。 |

## 排查顺序

检查线程复用时，用两个独立凭据分别调用同一交易端点，比较每次看到的主体。

## 已有行为用例

| 要核对的行为                         | 对应用例                                                                                                                                         |
|--------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/shiro/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure` |
| 恢复原注册项，同时保留后来接管的实例 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/vertx/shiro/NativeAuthOwnershipTest.java) · `restoresPreviousAndPreservesReplacement`    |

## 从实际入口验收

框架启动参数见 [Vert.x 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用写账号向 `POST /auth/login` 提交 JSON 字段 `username` 和 `password`。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/vertx/shiro/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-vertx-shiro -am verify
```
