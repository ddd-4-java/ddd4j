# ddd4j-sample-helidon-satoken

**Helidon MP 在 Jersey 的请求、响应和结束事件之间维护 Sa-Token 上下文。** 若登录可以返回令牌但下一次取不到身份，从请求模型的创建与恢复查起。

## 先验证凭据格式

[HelidonSaTokenApplication](src/main/java/io/ddd4j/sample/helidon/satoken/HelidonSaTokenApplication.java) 通过
`server.port` 选择端口，默认
8080。它把交易资源作为应用实例的一部分注册，同时提供身份资源和过滤器。[OrderBeans](src/main/java/io/ddd4j/sample/helidon/satoken/OrderBeans.java)
在 CDI 中提供 `SaTokenSubjectProvider`，[NativeAuth](src/main/java/io/ddd4j/sample/helidon/satoken/NativeAuth.java)
管理原生授权组件。

| 请求                | 输入与可观察结果                                                                                                                                                                                         |
|---------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `POST /auth/login`  | 向 [AuthenticationResource](src/main/java/io/ddd4j/sample/helidon/satoken/AuthenticationResource.java) 提交 `username`、`password` 两个 JSON 字段。响应使用 `R` 包装，取 `data.token` 赋给 `LOGIN_TOKEN` |
| `GET /auth/me`      | `Authorization: Bearer <令牌>`，从 `data` 核对身份                                                                                                                                                       |
| `/orders/catalog`   | 带相同凭据并提供 `X-Tenant-Id`，付款另带 `Idempotency-Key`。`alice` 有读写权限，只读账号不能写入                                                                                                         |
| `POST /auth/logout` | 注销后用原令牌再读，应在交易调用前被拒绝                                                                                                                                                                 |

## 正常响应和连接中断在哪里汇合

```mermaid
flowchart TD
    A["NativeAuthFilter 保存原生模型"] --> B["SaHttpContext 绑定本次请求"] --> C["Jersey 选择资源方法"] --> D["CatalogTradeResource.authorize"]
    D -->|成功| E["CatalogResource 调用 JPA 交易"]
    D -->|拒绝| F["401 或 403"]
    E --> G["响应过滤器触发 cleanup"]
    F --> G
    B -->|请求结束兜底| H["RequestEvent.Type.FINISHED"]
    H --> I["检查本次模型所有权再恢复"]
    G --> I
```

[SaHttpContext](src/main/java/io/ddd4j/sample/helidon/satoken/SaHttpContext.java) 将请求头和临时存储适配给
Sa-Token。[NativeAuthFilter](src/main/java/io/ddd4j/sample/helidon/satoken/NativeAuthFilter.java) 把清理动作保存在本次请求上。响应过滤器和
Jersey 结束监听都可调用它，只有当前模型仍等于本次持有的对象才清理并恢复之前的模型。这个判断使异常、提前返回和断连也能安全收尾。

## 进入交易后怎样区分问题

[CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/satoken/adapter/web/resource/CatalogTradeResource.java)
重写共享 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)
的授权钩子。`SubjectKit` 获取主体后，GET 与批量查询 `POST /orders/catalog/goods/query/batch` 检查 `order:read`，取消单独要求
`order:cancel`，其余写操作检查 `order:write`。未匹配的 HTTP 方法要保留原生 405 和 `Allow`
。若已经得到支付金额冲突，说明请求已进入交易层，应追查 [JpaTradeSession](../ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/JpaTradeSession.java)
中锁定的订单。

资源销毁时 `releaseCatalog` 关闭交易 API。后端的权限桥和 DAO 是应用资源，不要在每次响应时卸载。

## 在本模块验证

[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/satoken/NativeAuthHttpTest.java) 覆盖真实服务器上的登录、业务拒绝、错误和断连，
`bearerSchemeCaseDoesNotChangeOrderAuthorization`
还检查方案大小写。[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/helidon/satoken/NativeAuthOwnershipTest.java)
对照注册失败、替换和调用者持有的 DAO。

| 观察结果                     | 代码中的断言                                                                                                                                      |
|------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生认证通过后访问共享订单   | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/helidon/satoken/NativeAuthHttpTest.java) · `actualNativeAuthenticationAndSharedOrder`          |
| 恢复之前使用的权限提供器实例 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/helidon/satoken/NativeAuthOwnershipTest.java) · `restoresExactPreviousPermissionProvider` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-helidon-satoken
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.helidon.satoken.HelidonSaTokenApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
