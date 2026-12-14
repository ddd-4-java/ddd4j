# ddd4j-sample-micronaut-shiro

## 传播的是本次 Shiro Subject

[NativeAuthFilter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-shiro/src/main/java/io/ddd4j/sample/micronaut/shiro/NativeAuthFilter.java)
取 Bearer 凭据，在 Micronaut 的 `PropagatedContext`
中放入 [NativeContext](src/main/java/io/ddd4j/sample/micronaut/shiro/NativeContext.java)
，再执行权限判断及下游交易。[NativeSubjectConfiguration](src/main/java/io/ddd4j/sample/micronaut/shiro/NativeSubjectConfiguration.java)
接入核心主体门面。容器中持有同一个 provider，每个请求仍应恢复自己的原生 Subject。

[AuthenticationController](src/main/java/io/ddd4j/sample/micronaut/shiro/AuthenticationController.java)
的登录产生可用于后续请求的凭据，登出使其失效。遇到一个用户看到另一个用户身份，先追传播元素在进入/退出线程时怎样绑定和恢复，再看
Realm 中的权限数据。不要在共享交易方法里重新登录。

交易接入位置见 [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/shiro/CatalogTradeController.java) → [CatalogApi](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                                                                                                                                             | 维护时关注的行为                                                                 |
|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| [NativeAuthFilter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-shiro/src/main/java/io/ddd4j/sample/micronaut/shiro/NativeAuthFilter.java) | 从请求进入过滤器到放行或拒绝，核对请求方法、路由及 Bearer 凭据。                 |
| [NativeContext](src/main/java/io/ddd4j/sample/micronaut/shiro/NativeContext.java)                                                                                                                                    | 跟踪原生主体在请求内的建立及恢复。复用线程后身份错误时，保留前一请求的退出路径。 |
| [NativeSubjectConfiguration](src/main/java/io/ddd4j/sample/micronaut/shiro/NativeSubjectConfiguration.java)                                                                                                          | 从 Micronaut 装配追到实际提供当前主体的后端。                                    |

## 排查顺序

若认证错误掩盖原生 404 或 405，先检查过滤器是否将访问判断施加在未匹配的交易操作上。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                        |
|------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------|
| 授权判断先于支付必填参数校验 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/shiro/NativeAuthHttpTest.java) · `authorizationPrecedesRequiredPaymentParameter`   |
| 路由失败后恢复调用线程状态   | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/micronaut/shiro/NativeAuthOwnershipTest.java) · `routeRestoresCallerThreadAfterFailure` |

## 从实际入口验收

框架启动参数见 [Micronaut 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用写账号向 `POST /auth/login` 提交 JSON 字段 `username` 和 `password`。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/shiro/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-micronaut-shiro -am verify
```
