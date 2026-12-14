# ddd4j-sample-quarkus-shiro

## 每次交付给资源的 Subject 来自哪里

[ShiroRequestFilter](src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRequestFilter.java) 从请求凭据构造或取得当次
Subject，绑定到 Shiro `ThreadContext`，检查身份和目标操作，必要时用 401 或 403
中止请求。[ShiroRuntimeConfig](src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRuntimeConfig.java)
装配原生安全组件，[CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/shiro/CatalogTradeResource.java)
只在授权通过后处理交易。核心与 Shiro 看见的当前主体必须对应同一次请求。

过滤器退出时恢复原线程的主体。修改过滤顺序需兼顾授权拒绝与正常资源返回，特别是同一工作线程接着处理另一租户的场景。请求作用域的清理不能靠应用停机时重置安全管理器代替。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                             | 维护时关注的行为                                                                             |
|------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------|
| [ShiroRuntimeConfig](src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRuntimeConfig.java)     | 从启动事件建立的 SecurityManager 追到 Realm 的身份与权限读取。关闭时核对被销毁的是哪个实例。 |
| [ShiroRequestFilter](src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRequestFilter.java)     | 检查请求凭据如何进入当前 Subject，以及业务资源前的拒绝处理。                                 |
| [CatalogConfiguration](src/main/java/io/ddd4j/sample/quarkus/shiro/config/CatalogConfiguration.java) | 从 CDI 提供的交易 API 追到数据库装配，区分访问被拦截与业务事务失败。                         |

## 排查顺序

若只有同进程的第二个应用异常，保留两个 SecurityManager 的注册及关闭顺序。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                                  |
|------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| 匿名和只读请求均不能创建订单 | [NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/shiro/NativeSharedOrderAuthTest.java) · `anonymousAndReadOnlyRequestsDoNotCreateOrders` |

## 从实际入口验收

框架启动参数见 [Quarkus 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

向 `POST /auth/login` 提交 JSON 字段 `username`、`password`，从响应的 `token` 取值。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/shiro/NativeSharedOrderAuthTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-quarkus-shiro -am verify
```
