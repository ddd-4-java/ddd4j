# ddd4j-sample-micronaut-shiro

**请求使用哪个安全管理器，取决于 [NativeAuth](src/main/java/io/ddd4j/sample/micronaut/shiro/NativeAuth.java)
创建的实例。** [MicronautShiroApplication](src/main/java/io/ddd4j/sample/micronaut/shiro/MicronautShiroApplication.java)
启动容器，[application.yml](src/main/resources/application.yml) 默认端口 8086。这里显式使用 `auth.manager()`
创建主体，避免覆盖调用进程的全局安全管理器。

[CatalogConfiguration](src/main/java/io/ddd4j/sample/micronaut/shiro/start/config/CatalogConfiguration.java)
在容器内将连接配置与领域事件发布器组装成单例 `CatalogApi`，关闭时释放资源。交易控制器只注入该实例，鉴权过滤器负责请求身份。

## 先从会话 ID 还原 Subject

`POST /auth/login` 使用 `username` 和 `password` 组成的
JSON。[AuthenticationController](src/main/java/io/ddd4j/sample/micronaut/shiro/AuthenticationController.java) 返回顶层
`token`，内容为原生会话 ID。把它赋给 `LOGIN_TOKEN`，发 `Authorization: Bearer <会话ID>` 到 `GET /auth/me` 并检查
`principal`。同一凭据用于 `/orders/catalog` 交易。

```mermaid
flowchart TD
    A["匹配到路由"] --> B["Subject.Builder 使用本应用 manager"] --> C["从 Bearer 设置 sessionId"] --> D["NativeContext 传播 Subject"] --> E["过滤器认证授权"] --> F["当前请求的控制器"]
    A -->|无匹配| G["保留原生路由结果"]
    E -->|无权| H["先拒绝，不调用交易"]
    F --> I["ThreadState.restore 恢复进入前的绑定"]
```

在 1.0.x，查看[认证适配包](src/main/java/io/ddd4j/sample/micronaut/shiro/)中的 `NativeAuthInterceptor`。它在控制器执行线程取得当前请求，进入方法前安装原生上下文，退出时恢复先前的线程状态。

在 2.0.x 和 3.0.x，同包的 `NativeAuthFilter` 同时向
`MutablePropagatedContext`
添加传播元素，并在当前过滤器的作用域内安装它。[NativeContext](src/main/java/io/ddd4j/sample/micronaut/shiro/NativeContext.java)
的 `updateThreadContext` 创建 `SubjectThreadState` 并 `bind`，退出时调用同一状态的
`restore`。[NativeSubjectConfiguration](src/main/java/io/ddd4j/sample/micronaut/shiro/NativeSubjectConfiguration.java) 提供
`ShiroSubjectProvider`，使用方读取当前线程已恢复的身份。不要把请求 Subject 保存到单例控制器。

## 改动一条写路由时

- `RouteMatch` 缺失时继续交给 Micronaut。已匹配且非登录请求先验证身份。`SampleRealm` 给 `alice` 读写权限，只读账号只能读。取消根据匹配的
  `@Post` 模板单独要求 `order:cancel`。
- 通过 `POST /orders/catalog/goods/query/batch` 按编码列表读取时，过滤器只检查 `order:read`。商品改价、删除都需要
  `order:write`。用同一个只读会话分别验证读取成功、改价与删除被拒。
- 用匿名和只读身份请求一笔缺少幂等键的支付，应分别先得到 401 和
  403。合法写入才进入 [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/shiro/adapter/web/controller/CatalogTradeController.java)
  ，由 [CatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)
  衔接 [MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)。
  `X-Tenant-Id` 仍是独立必填的交易维度。
- 当授权已通过却查不到订单，比较事务租户和单号。登录后立即返回 401 则检查会话与应用管理器。登出调用 `POST /auth/logout`
  ，旧会话不能再通过身份校验。

## 谁验证退出现场

让业务处理故意失败，再观察调用线程之前的 Subject。若测试中预先放入了外层身份，退出时应恢复同一对象。关闭容器后另查进程级安全管理器，不要依靠清空全局状态通过测试。

## 在本模块验证

[NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/micronaut/shiro/NativeAuthOwnershipTest.java) 的
`applicationKeepsCallerVmManager`
检查进程级边界，[NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/shiro/NativeAuthHttpTest.java) 的
`unmatchedRoutesKeepNativeHttpStatus` 与 `nativeLoginAndOrderAuthorization` 检查真实请求。

| 观察结果                     | 代码中的断言                                                                                                                                    |
|------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------|
| 授权判断先于支付必填参数校验 | [NativeAuthHttpTest](src/test/java/io/ddd4j/sample/micronaut/shiro/NativeAuthHttpTest.java) · `authorizationPrecedesRequiredPaymentParameter`   |
| 路由失败后恢复调用线程状态   | [NativeAuthOwnershipTest](src/test/java/io/ddd4j/sample/micronaut/shiro/NativeAuthOwnershipTest.java) · `routeRestoresCallerThreadAfterFailure` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-micronaut-shiro
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.micronaut.shiro.MicronautShiroApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL` 使用实际监听地址，不附加交易路由。登录后将原始凭据保存在
`LOGIN_TOKEN`，命令会补齐请求头格式。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
CATALOG_TEST_TOKEN="Bearer $LOGIN_TOKEN" python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode auth --auth-header Authorization --check-legacy-routes
```
