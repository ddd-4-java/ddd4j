# ddd4j-sample-quarkus-satoken

## JAX-RS 过滤器把 Bearer 转成 Sa-Token 可读的请求

[SaTokenRequestFilter](src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRequestFilter.java) 读取
Authorization，将 Bearer 值放入以 `StpUtil.getTokenName()` 命名的请求头映射。其 `authorize` 检查登录状态及路径要求的权限，拒绝时用
`abortWith`
提前结束。放行后 [CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/satoken/CatalogTradeResource.java)
才能把请求带给共享交易 API。外来凭据名称和后端读取名称在此处转换。

登录、RBAC
数据由样例的 [AuthenticationResource](src/main/java/io/ddd4j/sample/quarkus/satoken/rbac/AuthenticationResource.java)
等组件提供。后端会话失效与数据库中的订单状态独立。要改权限覆盖范围，从过滤器判定方法和路径开始，要改支付规则则从共享聚合追起。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                               | 维护时关注的行为                                                                  |
|--------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------|
| [SaTokenRuntimeConfig](src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRuntimeConfig.java) | 从 CDI 启动和关闭回调追踪本实例安装的 Sa-Token 组件，检查应用退出时恢复谁的状态。 |
| [SaTokenRequestFilter](src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRequestFilter.java) | 沿请求检查凭据、作用域与进入资源方法前的权限结果。                                |
| [CatalogConfiguration](src/main/java/io/ddd4j/sample/quarkus/satoken/config/CatalogConfiguration.java) | 从交易 API 的生产入口核对 JDBC 配置和当前应用实例使用的服务。                     |

## 排查顺序

排查登录成功但无法访问交易时，先核对请求头与过滤器取得的身份，再检查路径实际要求的权限。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                                   |
|------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 未授权请求无法读取或创建订单 | [NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/satoken/NativeSharedOrderAuthTest.java) · `unauthorizedRequestsCannotReadOrCreateOrders` |
| 资源使用应用级作用域         | [ResourceScopeContractTest](src/test/java/io/ddd4j/sample/quarkus/satoken/ResourceScopeContractTest.java) · `resourcesAreApplicationScoped`                |

## 从实际入口验收

框架启动参数见 [Quarkus 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

向 `POST /auth/login` 提交 JSON 字段 `username`、`password`，从响应的 `token` 取值。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/satoken/NativeSharedOrderAuthTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-quarkus-satoken -am verify
```
