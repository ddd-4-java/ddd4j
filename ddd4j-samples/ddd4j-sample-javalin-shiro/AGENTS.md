# ddd4j-sample-javalin-shiro

**Javalin 通过 Jetty 过滤器把请求头里的会话标识还原为原生 Shiro
Subject。** [JavalinShiroApplication](src/main/java/io/ddd4j/sample/javalin/shiro/JavalinShiroApplication.java) 默认端口
7000，可用 `-Dsample.port` 调整。身份数据由 Guice 提供，交易持久化走 MyBatis-Plus。

[CatalogTradeRoutes](src/main/java/io/ddd4j/sample/javalin/shiro/adapter/web/route/CatalogTradeRoutes.java)
只登记交易路由并传递请求参数。登录、权限检查和请求结束后的身份清理由当前宿主负责。

## 复现一次身份交接

1. [AuthModule](src/main/java/io/ddd4j/sample/javalin/shiro/config/AuthModule.java) 注册 RBAC
   协作者，[RbacConfig](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java)
   初始化示例角色与权限。`POST /auth/login` 接收 JSON 字段 `loginId` 与 `password`
   ，登录名字段要与 [AuthenticationController](src/main/java/io/ddd4j/sample/javalin/shiro/adapter/web/controller/AuthenticationController.java)
   的请求对象一致。
2. 登录通过 `SubjectKit.login` 返回会话凭据。原始 HTTP 正文由 `R.ok(result)` 包装。把 `data.token` 赋给 `LOGIN_TOKEN`，用
   `ddd4j-token` 请求头访问 `GET /auth/me`。不要附加 Bearer 前缀。
3. [NativeAuthLifecycle](src/main/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycle.java) 从头取值，传入
   `Subject.Builder.sessionId`。先把构造出的 Subject 绑定到 Shiro，再在 DDD4J 作用域绑定 provider
   取得的主体。若只恢复其中一个，订单权限判断和业务读取的身份可能不一致。

```mermaid
sequenceDiagram
    participant S as Servlet Filter
    participant N as Shiro ThreadContext
    participant J as Javalin
    participant O as CatalogEndpoints
    S->>N: 保存原资源，绑定本次 Subject
    S->>J: 绑定框架主体后继续
    alt 未登录或缺少路由权限
        J-->>S: 返回 401 或 403
    else 允许
        J->>O: 传租户、单号、幂等键和正文
        O-->>J: 返回交易结果
    end
    S->>N: 退出时恢复原有资源集合
```

## 匹配路由后再判权限

`before` 调用 `authenticateOrder`，`beforeMatched` 调用 `authorizeMatchedOrder`。已登录用户可以通过 GET 读取
`/orders/catalog/` 下的商品和订单，也可以通过 `POST /orders/catalog/goods/query/batch` 批量读取商品。取消匹配
`/orders/catalog/orders/{orderNo}/cancel`，要求 `order:cancel`，其余交易写入要求 `order:pay`
。缺少权限时保留订单错误体并跳过后续处理。尾斜杠变化不应改变命中的权限。

交易继续交给 [CatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java)。
`X-Tenant-Id` 选择租户，付款要求
`Idempotency-Key`。[MybatisPlusTradeSession](../ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java)
在授权通过后处理事务。`POST /auth/logout` 后重放旧凭据应失败。

## 生命周期排障

过滤器保存并恢复整个原生资源集合。即使主体提供器抛错，也要保留进入前的线程绑定。应用关闭则另行释放 Guice Runtime 和宿主资源，按当前
Injector 和 provider 的所有权恢复调用方现场。监听失败时检查原始异常，不能让清理异常覆盖原因。

## 验证只读账号的边界

`NativeAuthHttpTest.readerCanQueryButCannotMutateCatalog` 用 Shiro 登录得到原生令牌。带上 `ddd4j-token` 和 `X-Tenant-Id`
，先请求 `GET /orders/catalog/goods?name=Book`，再将 `["BOOK"]` 发到
`POST /orders/catalog/goods/query/batch`。[JavalinCatalogRoutes](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/javalin/JavalinCatalogRoutes.java)
根据 HTTP 方法和匹配模板识别只读请求。只有该批量查询 POST 享受查询权限，`POST /orders/catalog/goods/BOOK/skus`、
`PUT /orders/catalog/goods/BOOK/skus/prices` 与 `DELETE /orders/catalog/goods/BOOK` 均需写权限。测试断言三个请求均返回
403，随后仍能读取原商品。

## 在本模块验证

[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/shiro/NativeAuthHttpTest.java) 的
`failedStartRestoresLiveApplicationAndClosingRestoresPriorSpi` 验证启动回滚，
`clientCancellationStillClosesNativeWorkerScope`
验证断连。[AuthModuleInjectionContractTest](src/test/java/io/ddd4j/sample/javalin/shiro/config/AuthModuleInjectionContractTest.java)
检查依赖注入。

| 观察结果                       | 代码中的断言                                                                                                                                            |
|--------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------|
| 交易权限拒绝时沿用订单错误体   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/javalin/shiro/NativeAuthHttpTest.java) · `orderAuthorizationDenialsUseTheOrderEnvelope`              |
| 主体提供器抛错后恢复调用方绑定 | [NativeAuthLifecycleTest](src/test/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycleTest.java) · `restoresCallerBindingsWhenSubjectProviderThrows` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-javalin-shiro
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.javalin.shiro.JavalinShiroApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="$LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header ddd4j-token --check-legacy-routes
```

## 撤权与账户资料

`RbacConfig.initSeedData` 同时初始化用户、角色和权限目录。Shiro Realm、HTTP
入口与授权服务共享这三份仓储。用户直授独立于角色继承授权，角色和继承的权限只有在相应目录记录存在且启用时才有效。删除角色或权限也清除对应关联，重建同名记录不会恢复旧授权。见
`RbacConfigContractTest.returnsImmutablePermissionAndRoleSnapshots`。
