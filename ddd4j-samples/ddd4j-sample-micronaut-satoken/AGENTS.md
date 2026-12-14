# ddd4j-sample-micronaut-satoken

## 请求进入另一个线程时，Sa-Token 靠什么识别用户

[NativeAuthFilter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-satoken/src/main/java/io/ddd4j/sample/micronaut/satoken/NativeAuthFilter.java)
将 Micronaut 请求适配成 [SaHttpContext](src/main/java/io/ddd4j/sample/micronaut/satoken/SaHttpContext.java)
，再用 [NativeContext](src/main/java/io/ddd4j/sample/micronaut/satoken/NativeContext.java) 接入 `PropagatedContext`。这样
native token 读取和权限检查能随请求传播。下游交易控制器沿用本次身份。过滤器对未登录和缺权限分别响应，只有被允许的请求进入共享交易调用。

[NativeSubjectConfiguration](src/main/java/io/ddd4j/sample/micronaut/satoken/NativeSubjectConfiguration.java)
把后端主体提供器暴露给容器。provider 可以是应用组件，包含头、响应和临时存储的 Sa-Token
请求对象却应按请求创建和恢复。调整其中一个生命周期时，不应让另一个请求继承其凭据。

交易接入位置见 [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/satoken/CatalogTradeController.java) → [CatalogApi](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                                                                                                                                                 | 维护时关注的行为                                                                     |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------|
| [NativeAuthFilter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-satoken/src/main/java/io/ddd4j/sample/micronaut/satoken/NativeAuthFilter.java) | 从匹配的请求追到原生凭据读取和访问决定，确认未匹配的路由仍使用服务器自身的处理规则。 |
| [SaHttpContext](src/main/java/io/ddd4j/sample/micronaut/satoken/SaHttpContext.java)                                                                                                                                      | Sa-Token 从此处读取 Micronaut 请求及存储。排查已登录仍为匿名时，核对绑定的请求对象。 |
| [NativeSubjectConfiguration](src/main/java/io/ddd4j/sample/micronaut/satoken/NativeSubjectConfiguration.java)                                                                                                            | 检查后端提供器如何暴露给容器，区分取不到上下文与选择了错误提供器。                   |

## 排查顺序

使用相同凭据连续访问两个不同端点，保留认证、授权和请求结束后的清理结果。

## 已有行为用例

| 要核对的行为                    | 对应用例                                                                                                                                            |
|---------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------|
| 授权判断先于支付必填参数校验    | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/satoken/NativeAuthHttpTest.java) · `authorizationPrecedesRequiredPaymentParameter`     |
| 原生 DAO 注册失败后撤销部分装配 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/micronaut/satoken/NativeAuthOwnershipTest.java) · `rollsBackWhenNativeDaoRegistrationFails` |

## 从实际入口验收

框架启动参数见 [Micronaut 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用写账号向 `POST /auth/login` 提交 JSON 字段 `username` 和 `password`。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/satoken/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-micronaut-satoken -am verify
```
