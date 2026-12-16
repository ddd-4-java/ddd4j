# ddd4j-sample-adapter-http

**宿主负责读写 HTTP，这里把请求转成命令或查询。Spring MVC 返回 `R<T>`
，跨宿主端点使用 [Reply](src/main/java/io/ddd4j/sample/adapter/http/response/Reply.java)。**
新增宿主时先决定要直接读取已提交订单，还是要显式投影，再决定采用资源继承或手动路由。该模块不拥有连接、Mapper 和事务。

## 同一协议只维护一份交易映射

| 宿主                         | 共享代码                                                                                                           | 入口负责                                                                          |
|------------------------------|--------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------|
| Spring MVC                   | [SpringCatalogController](src/main/java/io/ddd4j/sample/adapter/http/spring/SpringCatalogController.java)          | 普通及两个鉴权 WAR 继承交易方法。四个 WAR 共用商品管理控制器，CQRS 另接投影入口。 |
| Micronaut                    | [MicronautCatalogController](src/main/java/io/ddd4j/sample/adapter/http/micronaut/MicronautCatalogController.java) | 启用本地 Controller 及其执行器，阻塞式数据访问离开事件循环。                      |
| Javalin                      | [JavalinCatalogRoutes](src/main/java/io/ddd4j/sample/adapter/http/javalin/JavalinCatalogRoutes.java)               | 将鉴权后的路径前缀和端点交给原生路由注册器。                                      |
| Vert.x                       | [VertxCatalogRoutes](src/main/java/io/ddd4j/sample/adapter/http/vertx/VertxCatalogRoutes.java)                     | 绑定请求作用域并订阅返回的 `Mono`，公共分派不阻塞、不自行订阅。                   |
| Quarkus、Helidon、Dropwizard | [CatalogResource](src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)                           | 由本地容器提供路径、注入方式和关闭回调。                                          |

框架 API 在本工件只用 `provided`
编译。仅由运行入口选择对应依赖。独立商品的 [CreateGoodsRequest](src/main/java/io/ddd4j/sample/adapter/http/goods/CreateGoodsRequest.java)、[UpdateGoodsRequest](src/main/java/io/ddd4j/sample/adapter/http/goods/UpdateGoodsRequest.java)
保留原有 JSON 字段和访问器。Javalin
用 [GoodsResource](src/main/java/io/ddd4j/sample/adapter/http/javalin/goods/GoodsResource.java) 进行组件验证，Quarkus
的资源发现和条件启用仍在宿主。

## MVC 边界如何保持一致

- [SpringCatalogController](src/main/java/io/ddd4j/sample/adapter/http/spring/SpringCatalogController.java)
  从路径和请求头绑定可信字段，调用 `CatalogService`。商品和订单创建返回 HTTP 201，其余成功动作返回 200，外层均为 `R.success`
  。CQRS 的端点返回值由 [TradeResponses.respond](src/main/java/io/ddd4j/sample/adapter/http/spring/TradeResponses.java)
  转为同一结构，错误保留原状态。
- [CatalogManagementController](src/main/java/io/ddd4j/sample/adapter/http/spring/CatalogManagementController.java)
  管理分页、批查和商品维护。`POST /api/goods/query/batch` 是读操作。两种鉴权应用按方法上的业务动作授权，漏标权限必须拒绝。新路由同时覆盖上下文路径部署。不要仅按请求方法推断权限。
- [TradeFailureHandler](src/main/java/io/ddd4j/sample/adapter/http/spring/TradeFailureHandler.java) 将输入、缺失和冲突分别映射为
  400、404、409，HTTP 状态与响应体内的业务码均要核对。过滤器和原生鉴权失败由对应宿主收口。
- 标注 `@ApiModule` 和 `@ApiOperationLog`
  的动作由 [TradeOperationInterceptor](src/main/java/io/ddd4j/sample/adapter/http/spring/TradeOperationInterceptor.java)
  在完成回调记录。不要记录凭证或请求体。商品详情缓存使用租户和业务编码，只有写入成功后才失效。

## 把支付请求接到正确的重载

[CatalogEndpoints](src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java)
给同步入口规定了创建商品、查商品、下单、支付、取消、履约和查订单七种操作。[CatalogResource](src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)
绑定 JAX-RS 方法。非 JAX-RS 宿主从本框架取值后也应按同一顺序传参。支付的三个标识都是字符串，放错位置仍能编译。

```java
Reply reply = endpoints.confirmPayment(idempotencyKey, tenant, orderNo, body);
return Response.status(reply.getStatus())
        .type(MediaType.APPLICATION_JSON)
        .entity(reply.getBody())
        .build();
```

上例使用 JAX-RS 响应，`body` 是原请求文本。`Idempotency-Key`、`X-Tenant-Id` 和路径中的 `orderNo` 分别对应前三个参数。四参入口拒绝空白键后调用
`submitPayment`，原键一直传递到订单锁内。三参方法供内部调用，不能用于接收 HTTP 请求。交易重放使用数据库凭据，宿主缓存只负责其他路由。

```mermaid
flowchart TD
    H["宿主读取请求头、路径和正文"] --> K{"四参入口有幂等键吗"}
    K -->|否| B["400，命令未分派"]
    K -->|是| P["CatalogResponse.paymentAmount"]
    P -->|整数分值| C["ConfirmTradePaymentCmd"]
    C --> E["CatalogCommands 调用应用服务"]
    E -->|成功| R["Reply 携带订单和状态码"]
    P -->|解析异常| F["CatalogResponse.failure"]
    E -->|业务异常| F
    F -->|已知错误| R
    F -->|未知故障| X["交给宿主异常处理"]
```

[CatalogApi](src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)
由 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
注入应用服务、命令与查询总线。组装阶段注册 [CatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java)
和商品、订单查询处理器。创建商品和下单会把请求头中的租户及路径编号写回命令，避免正文替换调用目标。成功创建用 201，支付和查询用
200。`invoke` 把成功结果转换成 JSON 树。宿主应保留状态码和正文，避免外面再套一层成功对象。

## 一条请求出现 400、404 或 409 时

| 请求或异常                                                                                                                                                                                                                                                     | [CatalogResponse](src/main/java/io/ddd4j/sample/adapter/http/response/CatalogResponse.java) 的处理 | 应该在哪里查                                                                           |
|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------|
| 缺少 `paidAmountCent`、传字符串、小数或超出 long 范围                                                                                                                                                                                                          | 400                                                                                                | 金额用整数分，例如 `{"paidAmountCent":1200}`。负值还能通过数字解析，随后由应用校验拒绝 |
| JSON、参数或算术异常                                                                                                                                                                                                                                           | 400                                                                                                | 对照原始请求文本和应用校验                                                             |
| `NoSuchElementException`                                                                                                                                                                                                                                       | 404                                                                                                | 未找到、其他租户不可见、该门店不可售或尚未投影。异常没有消息时也有兜底文案             |
| [GoodsStateConflict](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/exception/GoodsStateConflict.java)                                                                                                                                      | 409                                                                                                | 重新读取商品及其全部规格后再修改                                                       |
| [DuplicateTradeKey](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/exception/DuplicateTradeKey.java) 或 [TradeOrderStateConflict](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/exception/TradeOrderStateConflict.java) | 409                                                                                                | 对照租户唯一键和锁定后的订单状态                                                       |
| 其他运行时异常                                                                                                                                                                                                                                                 | 重新抛出                                                                                           | 从宿主异常日志定位，避免把基础设施故障伪装为输入错误                                   |

## 替换读取方式时保持同一写入口

- `CatalogApi.order` 询问主查询总线。`goods` 也直接查业务数据。
- [CatalogCqrs](src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java) 接收同一
  API、宿主命令总线、专属投影与查询总线。有效租户和单号经过 `projectedOrder`
  读取 [CatalogOrderView](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/CatalogOrderView.java)。键为
  null 的参数校验回到普通入口，未命中快照不会自动查库补齐。
- [CatalogCqrsResource](src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogCqrsResource.java) 继承共享资源并增加
  `POST /projections/orders/{code}`。用同一租户先查、再投影、再查，随后支付并再次读取旧快照，最后重建并观察更新。资源前缀由宿主指定。
- [ReactiveCatalogApi](src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java) 复用支付解析、错误映射和
  `Reply`，调用方返回或订阅发布者。没有必要为它创建同步 `CatalogApi`。

### 响应式入口怎样装配

宿主把交易会话和事件发布器交给 [响应式装配](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/ReactiveCatalogRuntime.java)
的 `ReactiveCatalogRuntime.start(transactions, publisher)`
。这里接收 [ReactiveTradeSession](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeSession.java)
，驱动地址和凭据留在宿主选择的持久化实现中。
[ReactiveCatalogEndpoints](src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogEndpoints.java)
接收带幂等键的四参支付请求。解析后由 [ReactiveCatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/ReactiveCatalogCommands.java)
调用应用服务。沿用同步入口的响应契约，把 `Mono<Reply>` 交还给 Vert.x 或 WebFlux 测试容器，禁止在这里阻塞等待或二次订阅。

## JAX-RS 扩展点

[CatalogResource](src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java) 在转交 API 前调用 `authorize`
。默认钩子为空。[Helidon Shiro 资源](../ddd4j-sample-helidon-shiro/src/main/java/io/ddd4j/sample/helidon/shiro/adapter/web/resource/CatalogTradeResource.java)
和 [Dropwizard Sa-Token 资源](../ddd4j-sample-dropwizard-satoken/src/main/java/io/ddd4j/sample/dropwizard/satoken/adapter/web/resource/CatalogTradeResource.java)
重写这个方法，区分 `GET`、`CANCEL`
和其他写入。新增共享操作时保留授权调用，并核对依赖方法名的 [SaTokenRequestFilter](../ddd4j-sample-quarkus-satoken/src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRequestFilter.java)。
`closeCatalog` 由资源所有者在退出时调用。

## 用真实调用方验收

[CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 中
`catalogCommandsWriteBeforeProjectionAndProjectionRebuildsFromTradeTables`
检验读写分离。[JavalinCatalogCqrsHttpTest](../ddd4j-sample-javalin-cqrs/src/test/java/io/ddd4j/sample/javalin/cqrs/JavalinCatalogCqrsHttpTest.java)
经过手动路由，[QuarkusCatalogCqrsHttpTest](../ddd4j-sample-quarkus-cqrs/src/test/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCatalogCqrsHttpTest.java)
经过 JAX-RS，[SpringOrderHttpTest](../ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java)
覆盖
MVC，[SpringWebFluxHttpTest](../ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/webflux/SpringWebFluxHttpTest.java)
在测试作用域覆盖响应式
HTTP。[CatalogArchitectureTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java) 的
`jdbcAndHttpAreDistinctArtifacts` 用于防止 HTTP 与数据库装配重新耦合。修改共享 HTTP
契约时同时核对[交易探针](../scripts/check_catalog_trade.py)的状态断言。

从仓库根目录执行，容器测试需要 Docker。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-bootstrap,ddd4j-samples/ddd4j-sample-javalin-cqrs,ddd4j-samples/ddd4j-sample-quarkus-cqrs,ddd4j-samples/ddd4j-sample-spring -am verify
```
