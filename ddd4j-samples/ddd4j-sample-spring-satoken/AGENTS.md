# ddd4j-sample-spring-satoken

## 从登录响应的 token 到付款权限

[AuthenticationController](src/main/java/io/ddd4j/sample/spring/satoken/AuthenticationController.java) 登录时调用
`StpUtil.login` 并返回 token。下一次交易请求使用本示例配置的 `satoken`
请求头。[SaTokenConfiguration.addInterceptors](src/main/java/io/ddd4j/sample/spring/satoken/SaTokenConfiguration.java)
为受保护路径检查登录状态与操作权限。通过后 [CatalogTradeController.confirmPayment](src/main/java/io/ddd4j/sample/spring/satoken/CatalogTradeController.java)
才把租户、单号、金额和幂等键交给共享交易入口。

原生认证异常由 [NativeAuthExceptionHandler](src/main/java/io/ddd4j/sample/spring/satoken/NativeAuthExceptionHandler.java)
转成 HTTP 应答。未认证、缺少支付权限与订单金额冲突分别发生在不同位置。前两类拒绝应止于交易写入之前。登出后的请求需用同一个旧
token 才能观测会话失效。

交易接入位置见 [CatalogTradeController](src/main/java/io/ddd4j/sample/spring/satoken/CatalogTradeController.java) → [CatalogApi](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `satoken: <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                                   | 维护时关注的行为                                                             |
|------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------|
| [AuthenticationController](src/main/java/io/ddd4j/sample/spring/satoken/AuthenticationController.java)     | 先核对登录请求的参数来源与返回凭据的形式，再把相同凭据传给交易请求。         |
| [SaTokenConfiguration](src/main/java/io/ddd4j/sample/spring/satoken/SaTokenConfiguration.java)             | 排查凭据被拒绝时，检查 Spring 装配的 Sa-Token 配置及登录后的权限来源。       |
| [NativeAuthExceptionHandler](src/main/java/io/ddd4j/sample/spring/satoken/NativeAuthExceptionHandler.java) | 认证异常的 HTTP 状态和响应体从这个处理器追踪，检查拒绝操作是否在写入前结束。 |

## 排查顺序

该示例使用自己的 token 请求头，沿登录响应和交易请求逐步对照凭据，避免用其他示例的 Bearer 约定判断。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                         |
|----------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| 原生认证及请求结束后的清理 | [SpringSatokenHttpTest](src/test/java/io/ddd4j/sample/spring/satoken/SpringSatokenHttpTest.java) · `nativeAuthAndRequestCleanup` |

## 从实际入口验收

框架启动参数见 [Spring 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用 `POST /auth/login` 传入请求参数 `username`、`password`。响应正文就是令牌。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="$LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header satoken --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [SpringSatokenHttpTest](src/test/java/io/ddd4j/sample/spring/satoken/SpringSatokenHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-spring-satoken -am verify
```
