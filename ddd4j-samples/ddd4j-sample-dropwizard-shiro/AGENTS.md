# ddd4j-sample-dropwizard-shiro

**请求头中传的是会话
ID。** [DropwizardShiroApplication](src/main/java/io/ddd4j/sample/dropwizard/shiro/DropwizardShiroApplication.java)
为应用持有一份 [ShiroSession](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/ShiroSession.java)
，每个 Servlet 请求单独构造 Subject，不能把某个用户的主体缓存到 Jersey 单例里。

## 从配置到第一笔订单

用 [dropwizard-shiro.yml](src/main/resources/dropwizard-shiro.yml) 的业务端口 8092 访问交易，8093 是管理端口。启动前设置专用库连接。
`ConfiguredBundle` 在生命周期中创建原生安全组件，`Ddd4jBundle` 接入 `ShiroSubjectProvider`。`run` 向 Servlet 注册过滤器，向
Jersey 注册身份和订单资源。

1. `POST /auth/login`
   给 [AuthenticationResource](src/main/java/io/ddd4j/sample/dropwizard/shiro/AuthenticationResource.java) 发送 JSON 的
   `username` 与 `password`。取顶层 `token` 作为 `LOGIN_TOKEN`。
2. 后续请求使用 `Authorization: Bearer <会话ID>`。交易根路径为 `/orders/catalog`，另传 `X-Tenant-Id`。以有读写权的 `alice`
   建档、下单和支付。付款同时需要 `Idempotency-Key`。
3. 对同一单号用只读账号尝试写入，确认 403 且无新记录。注销使用 `POST /auth/logout`，旧会话再次请求应返回 401。

## 原生作用域为何要保存两个对象

```mermaid
flowchart TD
    A["NativeRequestFilter 取 Authorization"] --> B["ShiroRequestScope 保存 Subject 和 SecurityManager"] --> C["用应用 manager 与会话 ID 构造本次主体"] --> D["Jersey 调用 CatalogTradeResource.authorize"]
    D -->|允许| E["共享端点与 MyBatis 事务"]
    D -->|拒绝| F["认证或授权错误"]
    E --> G["分别恢复进入前的两个绑定"]
    F --> G
```

[NativeRequestFilter](src/main/java/io/ddd4j/sample/dropwizard/shiro/NativeRequestFilter.java)
通过提供函数取得已启动的后端。[ShiroRequestScope](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/ShiroRequestScope.java)
在 `Subject.Builder` 上设置会话标识并绑定两个对象。退出时分别检查当前绑定是否仍为本次实例。若其他组件已接管其中一个，保留接管结果。服务器工作线程可以复用，身份不能跨请求复用。

[CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/shiro/adapter/web/resource/CatalogTradeResource.java) 的
`authorize`
由 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)
在调用 API 前触发。商品与订单分页、`POST /orders/catalog/goods/query/batch` 都按 `GET` 传入，要求 `order:read`，`CANCEL` 对应
`order:cancel`，其他操作对应 `order:write`。无法匹配的 HTTP 方法仍由 Jersey 返回 405 和 `Allow`
。授权通过后才由 [MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)
从同一会话写主表和子表。

## 验证所有权

关闭单个应用应释放自己的认证资源和幂等缓存，不能移除调用方后来注册的缓存。停机时检查已断开连接的请求是否已在工作线程收尾。监听失败则对照仍在运行的实例是否继续使用原注册项。

## 在本模块验证

[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/dropwizard/shiro/NativeAuthOwnershipTest.java) 用
`leavesCallerProcessManagerInstalledWhileRunning` 和 `restoresWorkerBindingsAndPreservesLaterOwners`
分开验证进程与线程。[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/shiro/NativeAuthHttpTest.java) 另有
`failedBindRestoresPriorSubjectOwner` 和 `shutdownPreservesCallerReplacementAndLoadingCache`。

| 观察结果                             | 代码中的断言                                                                                                                                          |
|--------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/shiro/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure` |
| 恢复原注册项，同时保留后来接管的实例 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/dropwizard/shiro/NativeAuthOwnershipTest.java) · `restoresPreviousAndPreservesReplacement`    |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-dropwizard-shiro
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.dropwizard.shiro.DropwizardShiroApplication \
    server "$module/src/main/resources/dropwizard-shiro.yml"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
