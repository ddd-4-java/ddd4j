# ddd4j-sample-micronaut

**这个入口适合对照匿名请求与认证请求如何共用同一套 MyBatis
交易。** [MicronautOrderApplication](src/main/java/io/ddd4j/sample/micronaut/MicronautOrderApplication.java)
启动容器，[application.yml](src/main/resources/application.yml) 默认端口 8083，`ddd4j.web.default-authentication-mode` 为
`OPTIONAL`。验证严格认证时要显式启用必需模式。

## 从控制器追到提交

```mermaid
flowchart TD
    A["Micronaut HTTP 绑定头、路径和正文"] --> B["CatalogTradeController 的 BLOCKING 执行器"] --> C["CatalogRuntime 提供 CatalogApi"] --> D["MybatisTradeSession 打开 SqlSession"] --> E["Reply 转为 HttpResponse"]
    A -->|凭据端点| F["AuthenticationController"]
    D -->|回调失败| G["关闭未提交会话，交由共享层映射异常"]
```

[CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/adapter/web/controller/CatalogTradeController.java) 标在
`/api`，注入 [CatalogConfiguration](src/main/java/io/ddd4j/sample/micronaut/start/config/CatalogConfiguration.java)
通过 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
组装的 [CatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)
。工厂读取 `catalog.jdbc.url`、`catalog.db.user`、`catalog.db.password` 和领域事件发布器。
`@ExecuteOn(TaskExecutors.BLOCKING)`
把同步数据库调用放到阻塞执行器。容器可以复用控制器，不能在它的字段中保存某次 [MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)
创建的 Mapper。

[MicronautCatalogController](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/micronaut/MicronautCatalogController.java)
负责路径绑定和 JSON 响应。使用 `GET /api/orders?state=CONFIRMED&page=1&size=1` 检查已付款订单。未指定订单号的
`POST /api/orders` 应由路由器返回 405，`Allow` 包含 GET 且不包含 POST。改价只影响新订单，`PUT /api/goods/LUNCH/skus/prices`
传入 `{"prices":{"S1":1600}}` 后，再读旧订单应仍保留成交单价。

1. `POST /api/goods/{code}` 与 `POST /api/orders/{code}` 分别创建商品和订单。`X-Tenant-Id` 与路径参数决定归属。用两件单价
   1250 分的规格下单，总额应为 2500 分。
2. `POST /api/orders/{orderNo}/payment`
   接收可空的幂等头。缺失时仍交 [CatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java)
   的四参入口，得到约定的 400。成功后从 `Reply` 取原状态、JSON 类型与正文。
3. `GET /api/orders/{code}` 使用相同租户查回成交明细。仅改变租户时应得到 404。若支付结果正确但查询不对，先确认请求头，再检查订单与明细的租户条件。

## 分开验证认证、缓存和订单重试

| 改动               | 如何定位                                                                                                                                                                                                                            |
|--------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 默认策略或公开路径 | [AuthenticationController](src/main/java/io/ddd4j/sample/micronaut/AuthenticationController.java) 在 `POST /api/auth/tokens/{userId}` 签发凭据。必需模式匿名请求先被拒绝，再用 Bearer 访问交易                                      |
| 请求结果复用       | [MicronautSampleIdempotencyCache](src/main/java/io/ddd4j/sample/micronaut/MicronautSampleIdempotencyCache.java) 在上下文创建时注册 `ddd4j-web-idempotency`，TTL 为 300 秒，`@PreDestroy` 注销。比较请求时要保留租户、单号、键和内容 |
| 超时或重启后重试   | [TradeOrder](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java) 依据原键摘要、已保存金额和首次确认审计重放支付结果。缓存过期不会把已确认订单改回待支付                                        |

更换为自己的数据源时，保持同一事务的四个 Mapper 来自同一会话。不要在控制器里为明细查询另开连接。

## 在本模块验证

[MicronautOrderControllerTest](src/test/java/io/ddd4j/sample/micronaut/MicronautOrderControllerTest.java)
先验证认证要求、缺失幂等键与支付，再比较普通入口。HTTP 探针应连接允许匿名交易的实例。

| 观察结果                   | 代码中的断言                                                                                                                                                            |
|----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 登录和匿名交易使用相同四表 | [MicronautOrderControllerTest](src/test/java/io/ddd4j/sample/micronaut/MicronautOrderControllerTest.java) · `authenticatedAndAnonymousCatalogTradeUseTheSameFourTables` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-micronaut
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.micronaut.MicronautOrderApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```
