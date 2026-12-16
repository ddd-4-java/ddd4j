# ddd4j-sample-helidon-shiro

**从一次请求退出后线程上还应该留下谁来看这套实现。** [HelidonShiroApplication](src/main/java/io/ddd4j/sample/helidon/shiro/HelidonShiroApplication.java)
启动 Helidon MP，默认 `server.port` 为 8080。[NativeAuth](src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuth.java) 提供
Realm 和安全管理器，[OrderBeans](src/main/java/io/ddd4j/sample/helidon/shiro/OrderBeans.java) 向 CDI 暴露
`ShiroSubjectProvider`，交易资源随应用复用。

## 一次会话的使用方法

`POST /auth/login` 向 [AuthenticationResource](src/main/java/io/ddd4j/sample/helidon/shiro/AuthenticationResource.java)
提交 `username`、`password` 组成的 JSON。响应中的 `data.token` 是会话标识，保存为 `LOGIN_TOKEN`。带
`Authorization: Bearer <会话ID>` 请求 `GET /auth/me`，先确认 `data` 中的身份，再访问 `/orders/catalog`。`alice`
可读写交易，其他租户仍不能通过同号订单读到本租户数据。

## 一个请求中的绑定与释放

```mermaid
sequenceDiagram
    participant J as Jersey
    participant F as NativeAuthFilter
    participant T as Shiro ThreadContext
    participant R as CatalogTradeResource
    J->>F: 读取 Authorization
    F->>T: 保存原 Subject 和管理器
    F->>T: 绑定本次会话及应用管理器
    J->>R: 匹配资源并检查权限
    R-->>J: 交易结果或权限拒绝
    J->>F: 响应过滤或 FINISHED 事件
    F->>T: 在所有者线程按对象身份恢复
```

[NativeAuthFilter](src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuthFilter.java) 记录进入请求的线程，并利用一次性标记防止清理重复执行。清理时分别检查
Subject 与 SecurityManager，不能把别的线程或调用方刚绑定的对象直接移除。正常响应、业务异常、未授权和客户端断开都要检查最终现场。

## 哪些判断属于资源

[CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/shiro/adapter/web/resource/CatalogTradeResource.java)
继承 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)
。父资源把分页和 `POST /orders/catalog/goods/query/batch` 归入 GET 读取。它将 GET、CANCEL 和其余写操作交给 `authorize`，分别对应
`order:read`、`order:cancel`、`order:write`。先检查登录，后检查权限。`X-Tenant-Id` 和支付用的 `Idempotency-Key`
由交易入口继续读取。通过后 [JpaTradeSession](../ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/JpaTradeSession.java)
负责本次事务。

- 返回 401 时核对会话 ID、管理器和注销状态。`POST /auth/logout` 后旧凭据再次访问必须失效。
- 返回 403 时核对 Realm 授予的权限。正常匹配不到的请求方法应保持 Jersey 的 405 和 `Allow`。
- 正常登录却看到其他请求的身份时，对照进入前与退出后的原生绑定。销毁交易 API 的 `releaseCatalog`、关闭认证后端与清理线程是三个不同的动作。

## 在本模块验证

[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/helidon/shiro/NativeAuthOwnershipTest.java) 的
`applicationKeepsCallerVmManager` 对照进程级管理器，`requestFiltersRestoreCallerThreadBindings`
对照嵌套请求。[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/shiro/NativeAuthHttpTest.java) 还覆盖断连和
`unsupportedOrderMethodPreservesNativeAllowHeader`。

| 观察结果                   | 代码中的断言                                                                                                                                      |
|----------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生认证通过后访问共享订单 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/shiro/NativeAuthHttpTest.java) · `actualNativeAuthenticationAndSharedOrder`            |
| 过滤器恢复调用线程原有绑定 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/helidon/shiro/NativeAuthOwnershipTest.java) · `requestFiltersRestoreCallerThreadBindings` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-helidon-shiro
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.helidon.shiro.HelidonShiroApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
