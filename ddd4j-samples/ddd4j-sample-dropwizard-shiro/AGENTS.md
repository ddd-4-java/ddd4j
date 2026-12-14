# ddd4j-sample-dropwizard-shiro

## 安全管理器随应用，Subject 随请求

[DropwizardShiroApplication](src/main/java/io/ddd4j/sample/dropwizard/shiro/DropwizardShiroApplication.java) 建立认证后端并给
Jersey
注册交易和身份资源。[NativeRequestFilter.doFilter](src/main/java/io/ddd4j/sample/dropwizard/shiro/NativeRequestFilter.java)
读取 Authorization，在 [NativeScope](src/main/java/io/ddd4j/sample/dropwizard/shiro/NativeScope.java) 中用本次凭据绑定
Shiro 主体，通过检查才进入过滤链。scope 离开时恢复现场，避免 Dropwizard 复用线程时继承上次请求的会话。

[AuthenticationResource](src/main/java/io/ddd4j/sample/dropwizard/shiro/AuthenticationResource.java)
负责登录/登出，共享交易只接收已经授权的操作和租户。排查拒绝先区分原生主体是否登录、它是否拥有该操作，再看持久化结果。更改会话
TTL 也不应改变订单状态机。

交易接口前缀为 `/orders/catalog`，同时读取 `X-Tenant-Id`。本入口的认证请求头为 `Authorization: Bearer <登录凭证>`
。改鉴权时连续发送匿名、只读、获准写入和注销后重用旧凭证四组请求，核对拒绝写入的订单没有落库。

## 按改动定位源码

| 源码入口                                                                                             | 维护时关注的行为                                                                      |
|------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| [NativeRequestFilter](src/main/java/io/ddd4j/sample/dropwizard/shiro/NativeRequestFilter.java)       | 控制哪些 Jersey 请求进入原生身份与权限判断，改匹配逻辑时检查不支持的方法。            |
| [NativeScope](src/main/java/io/ddd4j/sample/dropwizard/shiro/NativeScope.java)                       | 跟踪请求绑定的 Shiro 主体和退出恢复。并发请求或中断时需确认释放的作用域属于本次请求。 |
| [AuthenticationResource](src/main/java/io/ddd4j/sample/dropwizard/shiro/AuthenticationResource.java) | 登录与登出从这里进入，核对会话终止后旧凭据访问相同订单的结果。                        |

## 排查顺序

处理权限问题时分开记录后端身份、交易资源要求的操作和 Jersey 返回的状态。

## 已有行为用例

| 要核对的行为                         | 对应用例                                                                                                                                              |
|--------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/shiro/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure` |
| 恢复原注册项，同时保留后来接管的实例 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/dropwizard/shiro/NativeAuthOwnershipTest.java) · `restoresPreviousAndPreservesReplacement`    |

## 从实际入口验收

框架启动参数见 [Dropwizard 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

用写账号向 `POST /auth/login` 提交 JSON 字段 `username` 和 `password`。将所得凭证赋给 `LOGIN_TOKEN`。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/shiro/NativeAuthHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-dropwizard-shiro -am verify
```
