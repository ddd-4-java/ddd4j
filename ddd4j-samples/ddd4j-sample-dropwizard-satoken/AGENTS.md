# ddd4j-sample-dropwizard-satoken

**Servlet 过滤器把 HTTP 请求交给 Sa-Token，Jersey 资源根据实际操作决定能不能写订单。** 排查时要区分请求模型没建立、登录令牌失效和资源权限不足。

## 以业务连接器访问登录端点

使用 [dropwizard-satoken.yml](src/main/resources/dropwizard-satoken.yml)
启动 [DropwizardSaTokenApplication](src/main/java/io/ddd4j/sample/dropwizard/satoken/DropwizardSaTokenApplication.java)
。业务端口 8090，管理端口
8091。应用默认构造器通过 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
取得交易 API，应事先配置专用 MySQL。`GET /health` 可检查资源可达性，不能证明身份或支付已经可用。

`POST /auth/login`
向 [AuthenticationResource](src/main/java/io/ddd4j/sample/dropwizard/satoken/AuthenticationResource.java) 提交 JSON 字段
`username` 和 `password`，响应顶层 `token` 是 `LOGIN_TOKEN`。用 `Authorization: Bearer <令牌>` 请求交易，另带
`X-Tenant-Id`。`alice` 在当前样例中具备读写权限，使用只读身份时不要期待建档成功。

## 跟踪一次尝试付款

```mermaid
flowchart TD
    A["Jetty REQUEST 分派"] --> B["NativeRequestFilter.doFilter"] --> C["NativeScope 安装 SaTokenContextModelBox"] --> D["Jersey 匹配到共享支付方法"] --> E["CatalogTradeResource.authorize"] --> F["通过后进入 MyBatis 交易"]
    D -->|未匹配方法| G["保留 405 与 Allow"]
    E -->|未登录或权限不足| H["401 或 403"]
```

[NativeRequestFilter](src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeRequestFilter.java) 将 `chain.doFilter`
包在 [NativeScope](src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeScope.java)
内。[SaHttpContext](src/main/java/io/ddd4j/sample/dropwizard/satoken/SaHttpContext.java) 从 Servlet
请求、响应和临时存储构建原生模型。请求退出时恢复原先的模型对象。带 `X-Request-Id` 的测试请求还会比较调用前后的框架上下文与原生绑定。

[CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/satoken/adapter/web/resource/CatalogTradeResource.java)
继承 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)
。父类先调用 `authorize`，再进入交易 API。GET 以及 `POST /orders/catalog/goods/query/batch` 要 `order:read`，取消传入逻辑操作
`CANCEL` 并要求 `order:cancel`，其余写入需要 `order:write`。付款获准后才处理 `Idempotency-Key`
和整数分值，[MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)
统一提交。

## 应用关停时要释放什么

`Managed.start`
创建 [SaTokenSession](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/SaTokenSession.java)
，仅在开启幂等时为当前 UUID 缓存名创建 300 秒本地缓存。关闭时按所有权移除缓存并释放认证组件。禁用缓存仍需运行认证生命周期。注销只调用
`POST /auth/logout`，不应关停整个身份后端。

若客户端中途断开，先等工作线程完成清理，再判断后端能否关闭。嵌套场景要恢复进入前的模型，不能只断言当前线程为空。

## 在本模块验证

[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/satoken/NativeAuthHttpTest.java) 的
`disabledCacheStillRunsAndStopsNativeAuth`、`disconnectedRequestFinishesBeforeNativeOwnerStops` 和
`unsupportedOrderMethodPreservesNativeAllowHeader`
覆盖三个不同出口。[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/dropwizard/satoken/NativeAuthOwnershipTest.java)
还要验证借用 DAO 的原有数据仍在。

| 观察结果                           | 代码中的断言                                                                                                                                                   |
|------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录凭据、交易权限、注销与业务失败 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/dropwizard/satoken/NativeAuthHttpTest.java) · `nativeCredentialsPermissionsLogoutAndBusinessFailure`        |
| 嵌套工作线程作用域恢复原请求       | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/dropwizard/satoken/NativeAuthOwnershipTest.java) · `nestedWorkerScopesRestoreTheExactEnclosingRequest` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-dropwizard-satoken
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.dropwizard.satoken.DropwizardSaTokenApplication \
    server "$module/src/main/resources/dropwizard-satoken.yml"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
