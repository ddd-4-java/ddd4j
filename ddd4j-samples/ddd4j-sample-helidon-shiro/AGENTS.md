# ddd4j-sample-helidon-shiro

## Jersey 结束一次请求时应恢复哪一个原生对象

[NativeAuthFilter](src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuthFilter.java) 保存先前的 Shiro Subject 和
SecurityManager，绑定该请求拥有的原生对象。退出时比较当前绑定的是否仍是自己装入的对象，再恢复前一个。[HelidonShiroApplication](src/main/java/io/ddd4j/sample/helidon/shiro/HelidonShiroApplication.java)
负责将这条过滤路径与交易资源一起装入应用。

[AuthenticationResource](src/main/java/io/ddd4j/sample/helidon/shiro/AuthenticationResource.java)
决定会话何时创建、何时撤销。[CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/shiro/CatalogTradeResource.java)
接收已授权的交易请求。资源抛错、权限提前拒绝、服务器工作线程随后复用，这些情况都需要按请求收尾。清除整个线程而忽略外层原有绑定会改变嵌套调用的身份。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                      | 维护时关注的行为                                                                 |
|-----------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| [NativeAuthFilter](src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuthFilter.java)         | 跟踪 Jersey 对交易请求的识别、认证和权限判断，尤其是资源方法未被调用的拒绝路径。 |
| [NativeAuth](src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuth.java)                     | 从原生 Shiro 组件追到主体、会话与应用关闭时的恢复。                              |
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/shiro/CatalogTradeResource.java) | 资源继承共享交易端点。错误状态先检查发生在过滤器还是资源调用内。                 |

## 排查顺序

对登出后重用凭据的请求，同时核对会话状态和目标交易数据有无变化。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                          |
|----------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生认证通过后访问共享订单 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/shiro/NativeAuthHttpTest.java) · `actualNativeAuthenticationAndSharedOrder`            |
| 过滤器恢复调用线程原有绑定 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/helidon/shiro/NativeAuthOwnershipTest.java) · `requestFiltersRestoreCallerThreadBindings` |

## 从实际入口验收

框架启动参数见 [Helidon MP 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

向 `POST /auth/login` 提交 JSON 字段 `username`、`password`，从响应的 `data.token` 取值。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/shiro/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-helidon-shiro -am verify
```
