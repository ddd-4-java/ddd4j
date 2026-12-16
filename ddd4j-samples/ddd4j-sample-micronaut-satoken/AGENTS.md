# ddd4j-sample-micronaut-satoken

**登录时有身份，切换执行线程后却读不到令牌，先检查传播元素。** 这里用 Micronaut 的 `PropagatedContext` 传递 Sa-Token
需要的请求模型。应用级 provider 和每次请求的临时模型各有归属。

[CatalogConfiguration](src/main/java/io/ddd4j/sample/micronaut/satoken/start/config/CatalogConfiguration.java)
在容器内将连接配置与领域事件发布器组装成单例 `CatalogApi`，关闭时释放资源。交易控制器只注入该实例，鉴权过滤器负责请求身份。

## 接入顺序

[MicronautSaTokenApplication](src/main/java/io/ddd4j/sample/micronaut/satoken/MicronautSaTokenApplication.java)
读取 [application.yml](src/main/resources/application.yml)，默认监听
8085。[NativeSubjectConfiguration](src/main/java/io/ddd4j/sample/micronaut/satoken/NativeSubjectConfiguration.java)
暴露主体提供器。[NativeAuth](src/main/java/io/ddd4j/sample/micronaut/satoken/NativeAuth.java) 管理权限桥和原生存储。向
`POST /auth/login` 提交 `username`、`password` 组成的
JSON，从 [AuthenticationController](src/main/java/io/ddd4j/sample/micronaut/satoken/AuthenticationController.java) 返回的顶层
`token` 取 `LOGIN_TOKEN`。后续用 `Authorization: Bearer <令牌>` 请求 `GET /auth/me`。

```mermaid
flowchart TD
    A["NativeAuthFilter 取得 RouteMatch"] --> B["SaHttpContext 适配头、响应和存储"] --> C["NativeContext 加入传播上下文"] --> D["当前线程绑定模型并校验权限"] --> E["CatalogTradeController 与 MyBatis"]
    A -->|未匹配| F["交回 Micronaut 返回原生状态"]
    D -->|失败| G["401 或 403"]
    E --> H["恢复原先的 SaTokenContextModelBox"]
```

在 1.0.x，查看[认证适配包](src/main/java/io/ddd4j/sample/micronaut/satoken/)中的 `NativeAuthInterceptor`。它在控制器执行线程取得当前请求，进入方法前安装原生上下文，退出时恢复先前的线程状态。

在 2.0.x 和 3.0.x，同包的 `NativeAuthFilter` 在阻塞执行器中调用
`RouteAttributes.getRouteMatch`。未匹配直接继续，保留 HTTP
原生错误。对已匹配请求，[SaHttpContext](src/main/java/io/ddd4j/sample/micronaut/satoken/SaHttpContext.java) 把 Bearer 映射到
Sa-Token 请求头，[NativeContext](src/main/java/io/ddd4j/sample/micronaut/satoken/NativeContext.java) 同时进入传播集合与当前
`propagate()` 作用域。`updateThreadContext` 保存前一份模型，`restoreThreadContext` 清除本次模型并恢复原请求、响应和存储。

## 验证授权先于交易

| 请求                                                   | 预期                                                                             |
|--------------------------------------------------------|----------------------------------------------------------------------------------|
| 未登录支付，并缺少幂等键                               | 先得到 401，不能提前变成交易字段错误                                             |
| 只读账号支付                                           | 先得到 403，不应发出数据库更新                                                   |
| `reader` 使用 `POST /orders/catalog/goods/query/batch` | 按已匹配的批量读取路由校验 `order:read`。对同一商品改价或删除都应返回 403        |
| `alice` 在 `/orders/catalog` 建档、下单、付款          | 具备 `order:read` 与 `order:write`，再由共享入口检查 `X-Tenant-Id`、幂等键和金额 |
| 匹配取消方法                                           | 根据 `@Post` 路由模板要求 `order:cancel`。不要把有尾斜杠的请求误判成普通写入     |

[CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/satoken/adapter/web/controller/CatalogTradeController.java)
只在过滤器放行后委托 [CatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)。[MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)
使用一笔会话完成主从表更新。`POST /auth/logout` 后再次请求受保护资源应被拒绝。若同一用户能正常读取但跨线程异常，分别检查传播、
`StpUtil.hasPermission` 与 DAO 存活期。

## 在本模块验证

[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/satoken/NativeAuthHttpTest.java) 同时包含
`unmatchedRoutesKeepNativeHttpStatus`、`bearerSchemeCaseDoesNotChangeOrderAuthorization` 和
`nativeLoginAndOrderAuthorization`。[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/micronaut/satoken/NativeAuthOwnershipTest.java)
还要证明调用方的 DAO 与原有 provider 没有被接管。

| 观察结果                        | 代码中的断言                                                                                                                                        |
|---------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------|
| 授权判断先于支付必填参数校验    | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/satoken/NativeAuthHttpTest.java) · `authorizationPrecedesRequiredPaymentParameter`     |
| 原生 DAO 注册失败后撤销部分装配 | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/micronaut/satoken/NativeAuthOwnershipTest.java) · `rollsBackWhenNativeDaoRegistrationFails` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-micronaut-satoken
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.micronaut.satoken.MicronautSaTokenApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
