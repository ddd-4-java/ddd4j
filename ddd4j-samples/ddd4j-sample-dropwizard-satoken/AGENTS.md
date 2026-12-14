# ddd4j-sample-dropwizard-satoken

## Jersey 资源之前的 Servlet 过滤链

[DropwizardSaTokenApplication](src/main/java/io/ddd4j/sample/dropwizard/satoken/DropwizardSaTokenApplication.java)
把认证组件、交易资源和过滤器接到 Dropwizard
Environment。[NativeRequestFilter.doFilter](src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeRequestFilter.java)
先为原生请求与响应创建 [NativeScope](src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeScope.java)，在该范围内完成鉴权、调用
`chain.doFilter`，随后恢复外层上下文。[SaHttpContext](src/main/java/io/ddd4j/sample/dropwizard/satoken/SaHttpContext.java)
负责将 Servlet 所见数据提供给 Sa-Token。

业务请求经筛选后进入 [CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/satoken/CatalogTradeResource.java)
，租户和幂等键再交给共享服务。要定位登录成功却无法付款，应分别观察 token 是否进入本次 scope、权限是否允许以及共享 API
是否实际收到付款。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                               | 维护时关注的行为                                                         |
|--------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------|
| [NativeRequestFilter](src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeRequestFilter.java)       | 从 Jersey 过滤阶段定位交易操作、认证结果与请求作用域。                   |
| [NativeScope](src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeScope.java)                       | 核对当前请求的 Sa-Token 上下文及退出时恢复的状态，断开连接时也要能释放。 |
| [AuthenticationResource](src/main/java/io/ddd4j/sample/dropwizard/satoken/AuthenticationResource.java) | 从登录资源取得凭据，再以本示例要求的请求头进入匹配的交易资源。           |

## 排查顺序

若未匹配的 HTTP 方法返回异常状态，核对过滤器是否保留 Jersey 的方法选择与 Allow 响应头。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                       |
|------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/satoken/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure`        |
| 嵌套工作线程作用域恢复原请求       | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/dropwizard/satoken/NativeAuthOwnershipTest.java) · `nestedWorkerScopesRestoreTheExactEnclosingRequest` |

## 从实际入口验收

框架启动参数见 [Dropwizard 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用写账号向 `POST /auth/login` 提交 JSON 字段 `username` 和 `password`。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/satoken/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-dropwizard-satoken -am verify
```
