# ddd4j-sample-helidon

**Helidon MP 通过两张注册清单暴露业务。** 确认交易请求对应哪个单例，再检查 JAX-RS 过滤器，最后追到 JPA
事务。只看资源类的注解还不能判断它如何被当前进程使用。

## 启动与资源选择

[HelidonOrderApplication](src/main/java/io/ddd4j/sample/helidon/HelidonOrderApplication.java) 的 `main` 使用
`server.port`，默认 8080。`start(int)` 创建应用并交给 `Server.builder().addApplication(...)`。从同包测试注入已有交易端点时使用
`start(int, CatalogEndpoints)`，可传端口 0。启动失败会尝试停止服务器并保留原异常，正常主进程安装停机钩子。

| 注册位置          | 注册内容                                                                                                                    | 使用方式                                                                                                                                                                  |
|-------------------|-----------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `getSingletons()` | 持有交易端点的 [CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/adapter/web/resource/CatalogTradeResource.java) | 类上挂载 `/api`，方法继承 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)。查看方法入参时要进入父类 |
| `getClasses()`    | [HelidonTokenResource](src/main/java/io/ddd4j/sample/helidon/HelidonTokenResource.java)、请求与响应过滤器、异常映射器       | `POST /api/auth/tokens/{userId}` 单独签发凭据。身份和错误处理随请求执行                                                                                                   |
| CDI 应用作用域    | [HelidonOrderBeans](src/main/java/io/ddd4j/sample/helidon/HelidonOrderBeans.java)                                           | 启动观察器按需创建 300 秒本地缓存，`@PreDestroy` 只移除本实例创建的缓存                                                                                                   |

## 一次请求经过哪些对象

```mermaid
flowchart TD
    A["JAX-RS 请求过滤器"] --> B["CatalogTradeResource"] --> C["CatalogResource.confirmPayment"] --> D["CatalogApi"] --> E["JpaTradeSession 独立事务"]
    A -->|认证失败| F["请求被拒绝"]
    E --> G["共享 Reply 转成 JAX-RS Response"] --> H["响应过滤器"]
```

默认构造器通过 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
创建共享
API。请求复用资源实例，[JpaTradeSession](../ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/JpaTradeSession.java)
每笔工作新建实体管理器。因此租户、订单和登录主体都不能作为资源实例字段。支付要同时传 `X-Tenant-Id`、`Idempotency-Key`
和整数分值。若支付后查不到记录，先核验单号和租户，再看本次 API 实际选中的库。

## 两种身份模式怎么对照

[microprofile-config.properties](src/main/resources/META-INF/microprofile-config.properties) 默认 `OPTIONAL`
，允许匿名访问。严格模式保留公开凭据入口，交易请求带 `Authorization` 的 Bearer
凭据。测试中启动第二个实例失败时要确保先前主体提供器仍有效。停止实例还要避免移除调用方拥有的普通缓存或加载缓存。

## 在本模块验证

[NativeBasicOrderTest](src/test/java/io/ddd4j/sample/helidon/NativeBasicOrderTest.java) 的
`explicitRequiredPreservesBearerEntry`、`failedNativeBindRestoresTheSubjectRegistration` 和
`verifiesAggregatePersistenceContract` 分别验证严格认证、启动回滚和 JPA
仓储。[HelidonOrderResourceTest](src/test/java/io/ddd4j/sample/helidon/HelidonOrderResourceTest.java) 用于核对资源行为。

| 观察结果                   | 代码中的断言                                                                                                                            |
|----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------|
| 匿名下单及带过滤条件的查询 | [NativeBasicOrderTest](src/test/java/io/ddd4j/sample/helidon/NativeBasicOrderTest.java) · `defaultsAllowAnonymousOrderAndFilteredQuery` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-helidon
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.helidon.HelidonOrderApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```
