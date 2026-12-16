# ddd4j-sample-quarkus-satoken

**从 [SaTokenRequestFilter](src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRequestFilter.java) 的
`authorize` 读起。** 这个样例同时包含按资源方法判断的交易授权和按注解判断的 RBAC 演示。只查看 `@SaCheckPermission`
会漏掉交易写入。

## 用一个登录响应发出交易请求

[application.properties](src/main/resources/application.properties) 默认使用 8083。`POST /auth/login` 接受 `username`、
`password` 两个 JSON
字段。[AuthenticationResource](src/main/java/io/ddd4j/sample/quarkus/satoken/adapter/web/resource/AuthenticationResource.java)
调用 [RbacService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/rbac/RbacService.java) 并返回顶层 `token`
。将此字段保存为 `LOGIN_TOKEN`。交易请求发送 `Authorization: Bearer <令牌>`，另传 `X-Tenant-Id`。付款还需 `Idempotency-Key`。

```mermaid
flowchart TD
    A["JAX-RS 在认证优先级进入过滤器"] --> B["按 Bearer 提取令牌"] --> C["以 StpUtil.getTokenName 写入请求头映射"] --> D["根据 ResourceInfo 选择授权规则"]
    D -->|交易资源| E["先登录，再按方法判断权限"]
    D -->|其他资源| F["检查登录、角色或权限注解"]
    E -->|通过| G["CatalogTradeResource 与 Panache"]
    E -->|拒绝| H["abortWith 终止请求"]
```

进入过滤器时先保留原模型，再建立本次 Sa-Token 请求、响应和存储。过滤器复制请求头、参数和 Cookie，识别 Bearer
方案并去掉分隔空格。若登录成功、交易始终 401，先查这个转换，再查后端 DAO。测试覆盖方案大小写与额外空格，不能把 `BearerX`
当作有效方案。

## 对照资源方法决定能否写入

| 路径或方法                                                | 允许条件                               | 检查方式                                                                                                                                     |
|-----------------------------------------------------------|----------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------|
| `goods`、`order`、`pageGoods`、`pageOrders`、`batchGoods` | 已登录即可读取                         | 已登录但订单不存在时应走交易的 404                                                                                                           |
| `cancelOrder`                                             | `order:cancel`                         | 单独测试，不能由普通付款权限推导                                                                                                             |
| 其他交易写入，包括 PUT 改价和 DELETE 删除                 | `order:pay`                            | 用 `user` 和 `admin` 对比同一笔写入，先确认被拒请求没有落库                                                                                  |
| RBAC 演示                                                 | 由方法或类上的登录、角色与权限注解决定 | 查看 [AuthorizationResource](src/main/java/io/ddd4j/sample/quarkus/satoken/adapter/web/resource/AuthorizationResource.java) 及注解的组合模式 |

[CatalogConfiguration](src/main/java/io/ddd4j/sample/quarkus/satoken/start/config/CatalogConfiguration.java) 从 CDI
配置和领域事件发布器构造应用级
API，[CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/satoken/adapter/web/resource/CatalogTradeResource.java)
将它传给 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)。
`/orders/catalog`
下通过授权的交易交给 [PanacheTradeSession](../ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/PanacheTradeSession.java)
。独立商品功能与 RBAC 内存数据不能证明四表事务已经提交。

## 清理分两次验证

响应过滤器和完成回调都能触发清理，只有当前模型仍是本请求持有的对象时才移除并恢复前一份。注销再登录应能继续访问，旧令牌必须失效。[SaTokenRuntimeConfig](src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRuntimeConfig.java)
负责应用级权限桥、配置和 DAO，关闭时保留外部提供的存储及后续替换的对象。

## 在本模块验证

[NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/satoken/NativeSharedOrderAuthTest.java) 的
`authorizedOrderUsesSharedStoreThroughPaymentAndLogout` 与 `disconnectedOrderReadCleansNativeContextOnDispatchThread`
覆盖写入、注销和断连。[SaTokenRuntimeOwnershipTest](src/test/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRuntimeOwnershipTest.java)
另查 DAO
借用与注册失败回滚。[ResourceScopeContractTest](src/test/java/io/ddd4j/sample/quarkus/satoken/ResourceScopeContractTest.java)
检查资源作用域。

| 观察结果                     | 代码中的断言                                                                                                                                               |
|------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 未授权请求无法读取或创建订单 | [NativeSharedOrderAuthTest](src/test/java/io/ddd4j/sample/quarkus/satoken/NativeSharedOrderAuthTest.java) · `unauthorizedRequestsCannotReadOrCreateOrders` |
| 资源使用应用级作用域         | [ResourceScopeContractTest](src/test/java/io/ddd4j/sample/quarkus/satoken/ResourceScopeContractTest.java) · `resourcesAreApplicationScoped`                |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。运行打包生成的应用，保留整个
`quarkus-app` 目录。

```sh
module=ddd4j-samples/ddd4j-sample-quarkus-satoken
./mvnw -pl "$module" -am verify
java -jar "$module/target/quarkus-app/quarkus-run.jar"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```

## 修改账户与授权

管理员通过 `PUT /admin/users/{id}` 发送 `UpdateUserCmd`。只提供 `displayName` 会保留原有状态和角色。显式提交
`disabled: false` 才解除禁用，提交 `roleCodes: []` 才清空按编码分配的角色。`PUT /admin/roles/{code}` 使用 `UpdateRoleCmd`
，同样区分未提供 `permissionCodes` 与显式清空。Sa-Token 经共享授权服务查询当前有效角色及权限。
