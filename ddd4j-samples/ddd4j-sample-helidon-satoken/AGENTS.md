# ddd4j-sample-helidon-satoken

## Jersey 请求事件如何承载 Sa-Token 上下文

[HelidonSaTokenApplication](src/main/java/io/ddd4j/sample/helidon/satoken/HelidonSaTokenApplication.java) 将交易资源与过滤器注册到
Helidon MP 的 JAX-RS 应用。[NativeAuthFilter](src/main/java/io/ddd4j/sample/helidon/satoken/NativeAuthFilter.java) 连接
Jersey 请求生命周期，用 [SaHttpContext](src/main/java/io/ddd4j/sample/helidon/satoken/SaHttpContext.java) 使 Sa-Token
看到本次请求、响应与存储，再按所需权限决定是否放行。结束路径要清除本次绑定，即使资源方法未正常返回。

[AuthenticationResource](src/main/java/io/ddd4j/sample/helidon/satoken/AuthenticationResource.java)
提供登录凭据，[CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/satoken/CatalogTradeResource.java)
使用共享交易服务。若登录成功但下一次请求被拒，先比对 Bearer 是否在正确请求阶段映射到原生上下文，再检查权限和业务租户。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                        | 维护时关注的行为                                                       |
|-------------------------------------------------------------------------------------------------|------------------------------------------------------------------------|
| [NativeAuthFilter](src/main/java/io/ddd4j/sample/helidon/satoken/NativeAuthFilter.java)         | 从 Jersey 请求和响应过滤阶段核对身份建立及释放，观察提前结束的请求。   |
| [SaHttpContext](src/main/java/io/ddd4j/sample/helidon/satoken/SaHttpContext.java)               | 跟踪用于认证的请求、响应和存储映射。凭据未读到时先对照原始 HTTP 头。   |
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/satoken/CatalogTradeResource.java) | 核对 JAX-RS 暴露的交易资源及其取得的共享端点，区分交易路由与登录路由。 |

## 排查顺序

若同一进程先后启动两个服务，核对请求使用的认证实例和服务器关闭时释放的资源。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                          |
|------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生认证通过后访问共享订单   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/satoken/NativeAuthHttpTest.java) · `actualNativeAuthenticationAndSharedOrder`          |
| 恢复之前使用的权限提供器实例 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/helidon/satoken/NativeAuthOwnershipTest.java) · `restoresExactPreviousPermissionProvider` |

## 从实际入口验收

框架启动参数见 [Helidon MP 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

向 `POST /auth/login` 提交 JSON 字段 `username`、`password`，从响应的 `data.token` 取值。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/satoken/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-helidon-satoken -am verify
```
