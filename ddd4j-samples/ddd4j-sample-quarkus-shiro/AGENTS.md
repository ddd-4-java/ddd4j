# ddd4j-sample-quarkus-shiro

**这个宿主把 Bearer 中的会话 ID 还原成 Shiro Subject，再交给 JAX-RS 交易资源。**
应用持有安全管理器，请求持有当前主体，数据库按租户持有订单。三者的生命周期互相独立。

## 先找到哪份 Realm 在判断权限

[ShiroRuntimeConfig](src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRuntimeConfig.java) 构造
`DefaultSecurityManager`，内部 `RbacRealm`
通过用户和角色仓储汇集权限。[SubjectConfig](src/main/java/io/ddd4j/sample/quarkus/shiro/config/SubjectConfig.java) 提供
DDD4J 的 Shiro
主体门面。[AuthenticationResource](src/main/java/io/ddd4j/sample/quarkus/shiro/adapter/web/resource/AuthenticationResource.java)
通过 [RbacService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/rbac/RbacService.java)
完成登录和注销。[application.properties](src/main/resources/application.properties) 默认监听 8084。

向 `POST /auth/login` 提交 JSON 的 `username` 和 `password`。从响应顶层取 `token` 作为 `LOGIN_TOKEN`。下一次请求把会话 ID
放在 `Authorization: Bearer <会话ID>`，不要改用 Servlet Cookie。支付同时需要租户和幂等头。

## 从一个受保护请求看分支

```mermaid
sequenceDiagram
    participant F as ShiroRequestFilter
    participant T as Shiro ThreadContext
    participant R as CatalogTradeResource
    participant P as Panache
    F->>T: 保存前一 Subject 并绑定会话对应主体
    alt 尚未认证
        F-->>F: 401，终止请求
    else 写权限不足
        F-->>F: 403，终止请求
    else 通过检查
        F->>R: 执行继承的交易方法
        R->>P: 当前租户的独立 JTA 事务
    end
    F->>T: 响应或请求完成时按对象身份恢复
```

[ShiroRequestFilter](src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRequestFilter.java) 用 `Subject.Builder`
关联请求中的会话。对 [CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/shiro/adapter/web/resource/CatalogTradeResource.java)
先要求认证。GET 查询和 POST 的 `batchGoods` 只要求登录。`cancelOrder` 要求 `order:cancel`，其他写入要求 `order:pay`，包括
PUT 改价、DELETE 删除。调整共享资源方法名时要同步核对这条判断。

[CatalogConfiguration](src/main/java/io/ddd4j/sample/quarkus/shiro/start/config/CatalogConfiguration.java) 生产应用级
`CatalogApi`，资源在 `/orders/catalog`
暴露 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)
的方法。用只读 `user` 建单先应被拒绝，用 `admin`
和相同单号再创建应成功。这样能同时验证前次没有发生副作用。[PanacheTradeSession](../ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/PanacheTradeSession.java)
只负责订单数据与事务。

## 两次恢复不要混在一起

1. 正常返回和客户端断开都可能触发过滤器清理。仅当当前 Subject 仍是本次绑定的对象时解除，再按原对象恢复调用方绑定。只校验“最后为空”会漏掉嵌套请求。
2. 应用销毁时检查进程级安全管理器是否仍属于当前样例。如果另一实例已经接管，不能用旧管理器覆盖它。`POST /auth/logout`
   是会话操作，不应销毁整个安全管理器。

## 在本模块验证

[NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/shiro/NativeSharedOrderAuthTest.java) 用
`authorizedOrderUsesSharedStoreAndSessionLogoutRevokesAccess` 及
`disconnectedReadRestoresThePrecedingNativeSubjectByIdentity`
覆盖两端。[ShiroRuntimeOwnershipTest](src/test/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRuntimeOwnershipTest.java)
专门检查进程级替换和无关线程绑定。

| 观察结果                     | 代码中的断言                                                                                                                                              |
|------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| 匿名和只读请求均不能创建订单 | [NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/shiro/NativeSharedOrderAuthTest.java) · `anonymousAndReadOnlyRequestsDoNotCreateOrders` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。运行打包生成的应用，保留整个
`quarkus-app` 目录。

```sh
module=ddd4j-samples/ddd4j-sample-quarkus-shiro
./mvnw -pl "$module" -am verify
java -jar "$module/target/quarkus-app/quarkus-run.jar"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

## 修改账户与授权

`AuthorizationResource` 先校验管理员身份，再由 `UpdateUserCmd` 和 `UpdateRoleCmd` 传递变更。`PUT /admin/users/{id}` 只发送
`displayName` 时，保留禁用状态与原有角色。显式发送 `roleCodes: []` 才清空按编码分配的角色。角色修改同样区分未提供
`permissionCodes` 与显式清空。Shiro Realm 经 `RbacService` 重新解析有效授权，停用的角色和权限不再生效。
