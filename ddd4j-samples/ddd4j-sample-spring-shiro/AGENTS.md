# ddd4j-sample-spring-shiro

## 为什么后续请求必须回传 JSESSIONID

[AuthenticationController](src/main/java/io/ddd4j/sample/spring/shiro/AuthenticationController.java) 用 Shiro Subject
登录，写入会话主体信息并返回该会话的 ID。客户端在后续请求中携带 `JSESSIONID`
cookie。[ShiroConfiguration.addInterceptors](src/main/java/io/ddd4j/sample/spring/shiro/ShiroConfiguration.java) 取当次请求的
Subject，检查受保护交易所要求的权限，然后才会调用 [CatalogTradeController](src/main/java/io/ddd4j/sample/spring/shiro/CatalogTradeController.java)
。会话是否匹配决定实际参与授权的是谁。

登录读取的是原生会话。业务租户仍来自交易请求的 `X-Tenant-Id`。返回 403 先看当前身份和权限，金额冲突再追共享订单聚合。把租户头当作凭据会混淆两个独立条件。

交易接入位置见 [CatalogTradeController](src/main/java/io/ddd4j/sample/spring/shiro/CatalogTradeController.java) → [CatalogApi](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Cookie: JSESSIONID=<登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                                 | 维护时关注的行为                                                               |
|----------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| [ShiroConfiguration](src/main/java/io/ddd4j/sample/spring/shiro/ShiroConfiguration.java)                 | 从 Spring 注册的 Shiro 组件追到安全管理器和授权配置，核对应用使用的 Realm。    |
| [AuthenticationController](src/main/java/io/ddd4j/sample/spring/shiro/AuthenticationController.java)     | 登录和登出是凭据生命周期两端，检查认证成功时返回的数据与登出后相同凭据的效果。 |
| [NativeAuthExceptionHandler](src/main/java/io/ddd4j/sample/spring/shiro/NativeAuthExceptionHandler.java) | 区分未登录与已登录但权限不足，检查原生异常最后映射的 HTTP 结果。               |

## 排查顺序

先保留本示例的实际登录响应，再发带租户的读写请求。缺少交易权限时还应确认业务写入没有发生。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                   |
|----------------------------|----------------------------------------------------------------------------------------------------------------------------|
| 原生认证及请求结束后的清理 | [SpringShiroHttpTest](src/test/java/io/ddd4j/sample/spring/shiro/SpringShiroHttpTest.java) · `nativeAuthAndRequestCleanup` |

## 从实际入口验收

框架启动参数见 [Spring 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用 `POST /auth/login` 传入请求参数 `username`、`password`。响应正文就是会话 ID。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="JSESSIONID=$LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Cookie --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [SpringShiroHttpTest](src/test/java/io/ddd4j/sample/spring/shiro/SpringShiroHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-spring-shiro -am verify
```
