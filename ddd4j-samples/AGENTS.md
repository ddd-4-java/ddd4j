# ddd4j-samples 开发指南

这里用七种 Java runtime 运行同一笔商品交易，从建商品、按规格下单，到确认支付、取消和履约。样例之间有意保留了不同的 HTTP
入口，让维护者能沿同一笔订单比较各宿主的接入方式。业务事实始终落在 `goods_spu`、`goods_sku`、`trade_order`、
`trade_order_item`
四张表中。切换框架时，路由、容器、线程模型和认证入口会变，成交价格的来源、谁能把订单置为已支付、何时提交事务仍由同一套代码决定。[样例聚合 POM](pom.xml) · [四表交易规格](../docs/superpowers/specs/2026-11-25-catalog-trade-sample.md)

## 六个共享模块分别拥有哪一段

| 模块                             | 为什么单独存在                                                                                                                                                                                                                                      | 从哪里追调用                                                                                                                                                                                                                                                                                                                        |
|----------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `ddd4j-sample-order-domain`      | `GoodsSpu` 和 `TradeOrder` 各自管理规格和订单明细。下单从目录报价复制成交名称、单价和数量，聚合汇总金额并进入 `AWAITING_PAYMENT`。以后目录改价，支付仍基于订单里的成交快照。领域还定义仓储端口、`TradeSession`、状态冲突和领域事件。                | [成交明细](ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/model/TradeOrderItem.java) · [订单聚合](ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java) · [事务端口](ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/gateway/TradeSession.java)    |
| `ddd4j-sample-order-application` | `client.command`、`client.query` 定义用例输入。`CatalogCommands` 和查询处理器将输入交给 `CatalogService`。服务决定哪些仓储操作必须在一次租户事务内完成，聚合决定状态能否转换。独立的订单快照视图也在这里。                                          | [命令执行器](ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/executor/CatalogCommands.java) · [应用服务](ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java)                                                                                                         |
| `ddd4j-sample-order-adapter`     | `CatalogEndpoints` 定义各服务器都能调用的商品交易入口。`CatalogApi` 解析输入、分派命令和查询、构造 `Reply`。`CatalogCqrs` 复用同一套写用例，另接宿主写总线和订单投影。JAX-RS 宿主还能复用 `CatalogResource` 和 `CatalogCqrsResource` 的 HTTP 方法。 | [端点契约](ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java) · [普通入口](ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java) · [CQRS 入口](ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java) |
| `ddd4j-sample-order-jdbc`        | `CatalogDatabase.open` 初始化样例四表，构造 MyBatis 会话工厂，返回 `TradeSession.Transactions` 实现。`MybatisRepositories` 将当前事务和租户交给两个仓储，负责主子表装配、锁定现有订单及写回状态。                                                   | [数据库和提交点](ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java) · [仓储实现](ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/persistence/MybatisRepositories.java)                                                                                     |
| `ddd4j-sample-order-start`       | `CatalogRuntime.start` 接受连接配置或 `DataSource`，组装 `CatalogDatabase → CatalogService → CatalogApi`，把时钟和事件发布器交给服务。默认发布器通过领域事件的 `publish()` 转给框架，也可由宿主显式传入。支付路由接管 Web 幂等的 SPI 声明放在此处。 | [组装入口](ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java) · [支付策略注册](ddd4j-sample-order-start/src/main/resources/META-INF/services/io.ddd4j.web.core.idempotency.ApplicationIdempotencyPolicy)                                                                                       |
| `ddd4j-sample-order-testkit`     | 提供样例间共用的 HTTP 测试传输及认证驱动契约。各宿主提供 `AuthSampleDriver`，共享断言观察登录、权限拒绝、异常、登出和主体清理。四表事务的验证入口另在 `order-start`。                                                                               | [认证断言](ddd4j-sample-order-testkit/src/main/java/io/ddd4j/sample/order/testkit/SampleContractAssertions.java) · [交易回归源码](ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java)                                                                                                               |

## 同一个宿主为什么有四组样例

| 样例组                         | 它要说明的事情                                                                                                                                                               | 写入后从哪里读订单                                                                                                             |
|--------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------|
| 普通交易 `ddd4j-sample-<宿主>` | 从 `/api` 把原生 HTTP 请求接到 `CatalogApi`。其构造器用 `CatalogCommands` 创建 `DefaultCommandBus`，用商品和订单的查询处理器创建 `DefaultQueryBus`。普通入口也经过命令分派。 | `CatalogApi.order → TradeOrderQueryHandler → CatalogService.order`，按租户读取已提交的订单与明细。                             |
| `-cqrs`                        | 在 `/orders/catalog` 复用同一个 `CatalogCommands`，向 `CatalogCqrs` 传入该宿主装配的写总线。它还创建只装有 `CatalogOrderView` 的 `DefaultQueryBus`。                         | 商品查询仍走 `CatalogApi.goods`。订单查询只取已投影的快照，调用 `POST /orders/catalog/projections/orders/{orderNo}` 才会刷新。 |
| `-satoken`                     | 在 `/orders/catalog` 前接入宿主自己的 Sa-Token 登录、会话绑定、路由鉴权和清理。通过检查后调用共享商品交易入口。                                                              | 使用普通交易查询。令牌和权限数据由原生安全组件维护。                                                                           |
| `-shiro`                       | 用同一套交易检验 Shiro Realm、Subject、会话和权限检查在该宿主如何工作。写操作放行后进入同一份订单代码。                                                                      | 使用普通交易查询。宿主负责请求结束后的 Subject 解绑。                                                                          |

28 个宿主模块来自 **七种 runtime × 四组样例**。Spring 普通模块可分别用 WebMVC 和 WebFlux 接入，同一个 Controller
服务两种启动方式。这个差别位于 HTTP 层，模块数仍是 28。端口、启动参数和独立运行方式见[样例运行说明](README.md)。

## 七种 runtime 如何接上订单

每行前两个链接指向普通与 CQRS 入口，后两个链接指向原生认证接线。沿同一行阅读，可以看到请求从哪个回调交给共享订单应用。

| runtime         | 原生入口和总线的归属                                                                                                                                                                          | 各变体源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
|-----------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Spring          | 普通控制器在 MVC 与 WebFlux 两种启动方式中复用，将同步业务调用放到 `boundedElastic`。CQRS 控制器注入 `CatalogCommandExecutor` 和容器的 `CommandBus`。两个原生鉴权示例用 MVC 拦截器接入。      | [普通](ddd4j-sample-spring/src/main/java/io/ddd4j/sample/spring/CatalogTradeController.java) · [CQRS](ddd4j-sample-spring-cqrs/src/main/java/io/ddd4j/sample/spring/cqrs/CatalogTradeController.java) · [Sa-Token](ddd4j-sample-spring-satoken/src/main/java/io/ddd4j/sample/spring/satoken/SaTokenConfiguration.java) · [Shiro](ddd4j-sample-spring-shiro/src/main/java/io/ddd4j/sample/spring/shiro/ShiroConfiguration.java)                                                                                                                                                                                                                   |
| Guice / Javalin | 普通入口在 `Javalin.create` 中安装 Web 适配器并显式注册路由。CQRS 的 `startCatalog` 把共享执行器交给 `JavalinCommandBus.create`，并用 Guice 的领域事件发布器接收交易事件。                    | [普通](ddd4j-sample-javalin/src/main/java/io/ddd4j/sample/javalin/JavalinSample.java) · [CQRS](ddd4j-sample-javalin-cqrs/src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java) · [Sa-Token](ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycle.java) · [Shiro](ddd4j-sample-javalin-shiro/src/main/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycle.java)                                                                                                                                                                                                                    |
| Quarkus         | CDI 启动资源用数据库配置和 `DomainEventPublisher` 创建 `CatalogApi`，继承共享 JAX-RS 资源。CQRS 资源注入 `CatalogCommandExecutor` 和 `CommandBus`，继承带投影路由的资源。                     | [普通](ddd4j-sample-quarkus/src/main/java/io/ddd4j/sample/quarkus/CatalogTradeResource.java) · [CQRS](ddd4j-sample-quarkus-cqrs/src/main/java/io/ddd4j/sample/quarkus/cqrs/CatalogTradeResource.java) · [Sa-Token](ddd4j-sample-quarkus-satoken/src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRequestFilter.java) · [Shiro](ddd4j-sample-quarkus-shiro/src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRequestFilter.java)                                                                                                                                                                                                 |
| Micronaut       | 普通 `@Controller` 用 `@ExecuteOn(BLOCKING)` 执行同步交易，构造器接收连接配置与发布器。CQRS 控制器注入容器管理的执行器和 `CommandBus`。                                                       | [普通](ddd4j-sample-micronaut/src/main/java/io/ddd4j/sample/micronaut/CatalogTradeController.java) · [CQRS](ddd4j-sample-micronaut-cqrs/src/main/java/io/ddd4j/sample/micronaut/cqrs/CatalogTradeController.java) · [Sa-Token](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-satoken/src/main/java/io/ddd4j/sample/micronaut/satoken/NativeAuthFilter.java) · [Shiro](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-shiro/src/main/java/io/ddd4j/sample/micronaut/shiro/NativeAuthFilter.java) |
| Vert.x          | 普通应用启动 runtime 后装配 `Router`，通过 `Ddd4jVertxContext.executeBlocking` 在工作线程执行交易。CQRS 应用显式创建 `VertxCommandBus` 和 `VertxDomainEventPublisher`，注册写路由与投影路由。 | [普通](ddd4j-sample-vertx/src/main/java/io/ddd4j/sample/vertx/VertxOrderRoutes.java) · [CQRS](ddd4j-sample-vertx-cqrs/src/main/java/io/ddd4j/sample/vertx/cqrs/VertxCqrsApplication.java) · [Sa-Token](ddd4j-sample-vertx-satoken/src/main/java/io/ddd4j/sample/vertx/satoken/VertxSaTokenApplication.java) · [Shiro](ddd4j-sample-vertx-shiro/src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java)                                                                                                                                                                                                                             |
| Helidon MP      | 普通 MP 应用把已组装的 `CatalogTradeResource` 作为 JAX-RS singleton 交给服务器。CQRS 资源显式用共享执行器构造 `DefaultCommandBus` 再创建 `CatalogCqrs`。                                      | [普通](ddd4j-sample-helidon/src/main/java/io/ddd4j/sample/helidon/HelidonOrderApplication.java) · [CQRS](ddd4j-sample-helidon-cqrs/src/main/java/io/ddd4j/sample/helidon/cqrs/CatalogTradeResource.java) · [Sa-Token](ddd4j-sample-helidon-satoken/src/main/java/io/ddd4j/sample/helidon/satoken/NativeAuthFilter.java) · [Shiro](ddd4j-sample-helidon-shiro/src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuthFilter.java)                                                                                                                                                                                                                  |
| Dropwizard      | 普通 `Application` 分别安装 runtime 和 Web Bundle，在 `run` 中向 Jersey 注册持有 `CatalogApi` 的资源。CQRS 资源用 `DropwizardCommandBus.create(application, executors)` 创建写总线。          | [普通](ddd4j-sample-dropwizard/src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderApplication.java) · [CQRS](ddd4j-sample-dropwizard-cqrs/src/main/java/io/ddd4j/sample/dropwizard/cqrs/CatalogTradeResource.java) · [Sa-Token](ddd4j-sample-dropwizard-satoken/src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeRequestFilter.java) · [Shiro](ddd4j-sample-dropwizard-shiro/src/main/java/io/ddd4j/sample/dropwizard/shiro/NativeRequestFilter.java)                                                                                                                                                                                 |

认证变体共用交易规则，但权限字符串由宿主选择。比如 Javalin Sa-Token 在已匹配的支付路由检查 `order:pay`，Vert.x Shiro 在
worker 上绑定原生 Subject，为支付检查 `order:write`。遇到 401 或 403，先看对应过滤器、路由和当前主体。通过鉴权后，金额不符的
409
才由订单聚合决定。[Javalin Sa-Token 路由鉴权](ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/JavalinSaTokenApplication.java) · [Vert.x Shiro 请求作用域](ddd4j-sample-vertx-shiro/src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java)

## 一笔支付确认，从 Javalin 的 HTTP 路由到 MySQL 提交

以普通样例 `JavalinSample.main → startBasic` 为例。它用 `CatalogRuntime.start()` 创建 `CatalogApi`，注册 Guice 的事件发布器，安装
`Ddd4jJavalinWeb`，再通过 `CatalogTradeRoutes.register(catalog)` 暴露端点。这个启动入口关闭 Bearer 认证，没有安装通用 HTTP
幂等租约。跟踪 `POST /api/orders/{orderNo}/payment`
时，可以直接看到订单业务如何处理重试。[启动与 SPI 注册](ddd4j-sample-javalin/src/main/java/io/ddd4j/sample/javalin/JavalinSample.java) · [支付路由](ddd4j-sample-javalin/src/main/java/io/ddd4j/sample/javalin/CatalogTradeRoutes.java)

```mermaid
sequenceDiagram
    participant H as Javalin 路由
    participant A as CatalogEndpoints / CatalogApi
    participant C as DefaultCommandBus / CatalogCommands
    participant S as CatalogService
    participant D as CatalogDatabase / MyBatis
    participant O as TradeOrder
    participant E as DomainEventPublisher
    H->>A: confirmPayment(幂等键, 租户, 订单号, 正文)
    A->>C: execute(ConfirmTradePaymentCmd)
    C->>S: confirmPayment(command)
    S->>D: execute(tenant) 并按订单号加行锁
    D-->>S: 已锁定的订单及明细
    S->>O: confirmPayment(金额, 时间)
    alt 首次有效确认
        O-->>S: 新订单状态及支付确认事件
        S->>D: updateById 并重读订单
        D-->>S: 提交成功，事务返回
        S->>E: publish(TradeOrderPaymentConfirmed)
    else 已确认且金额相同
        O-->>S: 原订单
        S->>D: 结束事务，无更新及新事件
    else 状态或金额冲突
        O-->>S: TradeOrderStateConflict
        S->>D: 异常退出，关闭未提交会话
    end
    A-->>H: Reply 的 HTTP 状态和 JSON
```

1. **宿主取参数，适配层校验 HTTP 契约。** 路由读取 `Idempotency-Key`、`X-Tenant-Id`、路径中的 `orderNo` 和原始正文。
   `CatalogEndpoints.confirmPayment` 的四参重载先拦空白键，直接返回 400。`CatalogApi` 要求 `paidAmountCent` 是能放进
   `long` 的 JSON 整数，然后构造 `ConfirmTradePaymentCmd(tenant, orderNo, amount)`。金额单位是分。幂等键在 HTTP
   边界完成校验，三个命令字段里没有这个键。[端点实现](ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java) · [支付命令](ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/client/command/ConfirmTradePaymentCmd.java)
2. **命令选执行器，应用服务开事务。** `DefaultCommandBus.execute` 按命令的具体类型查找执行器。
   `CatalogCommands.supportedCommands` 包含该支付命令，`execute` 将其交给 `CatalogService.confirmPayment`
   。服务校验租户、订单号和非负金额，然后调用 `change → transactions.execute(tenant, …)`
   。业务代码由此决定锁定、校验、写入必须是同一笔工作。[命令分派](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java) · [执行器](ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/executor/CatalogCommands.java) · [事务用例](ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java)
3. **仓储先锁当前租户的订单，聚合才判断能否支付。** `CatalogDatabase` 进入租户作用域并打开 `openSession(false)`。
   `orders.lockByOrderNo` 调用 `CatalogMapper.lockOrder`，按 `tenant_id`、`order_no` 和未删除条件读取
   `trade_order FOR UPDATE`，随后恢复包含成交明细的聚合。`TradeOrder.confirmPayment` 要求订单待支付，实付等于订单总额减商家优惠。首次成功产生
   `CONFIRMED`、实付金额、支付时间及 `TradeOrderPaymentConfirmed`
   。已确认且实付相同则返回原对象。[锁与更新 SQL](ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/persistence/CatalogMapper.java) · [聚合判断](ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)
4. **数据库先提交，应用再发领域事件。** 状态改变时 `orders.updateById` 更新一行并重读持久化结果，应用从变更后的聚合取出待发事件。事务回调成功后
   `CatalogDatabase` 才执行 `session.commit()`。发生异常则关闭未提交会话。`transactions.execute` 返回后，`CatalogService`
   才调用 `publisher.publish`。所以发布阶段失败时，数据库可能已经是已支付。当前支付链没有持久化待发事件或自动补投。
   `CatalogService.place` 对下单事件有可选的可靠写入扩展点，默认 `CatalogRuntime`
   使用三参构造器，支付路径也不经过该扩展点。[仓储写回](ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/persistence/MybatisRepositories.java) · [实际提交点](ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java)
5. **按业务事实返回结果。** 首次确认和同金额重试均返回 200。重试取回原订单和原支付时间，跳过更新和发布。金额或状态冲突返回
   409，找不到该租户下的订单返回 404，非法金额返回 400。`CatalogApi.invoke` 将这些结果转换为 `Reply`，Javalin 只把状态和
   JSON 写回连接。其他启用通用 Web 幂等的入口通过 `CatalogPaymentIdempotencyPolicy` 把两种支付 POST
   路径交回应用。因此即使换一个非空键，已确认订单的同金额重试仍由锁内的支付事实判定。全链路无需额外的支付去重表。[支付路由策略](ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogPaymentIdempotencyPolicy.java) · [HTTP 返回值](ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/Reply.java)

以现有 HTTP 探针里的 2500 分订单为例，先提交 2499 分得到 409，再提交 2500 分得到 200。用原键再提交 2500 分，返回值与首次成功完全相同。若改回
2499 分，仍返回
409。这四次请求一起区分了金额校验、成功重试和已支付后的冲突。[探针中的支付请求序列](scripts/check_catalog_trade.py)

## 如何读懂支付后的查询结果

普通入口读已提交的交易表。CQRS 入口的 `CatalogCqrs.order` 对有效租户和订单号分派 `ProjectedTradeOrderQuery`，只查当前进程的
`CatalogOrderView`。订单刚创建时，普通查询可读，首次投影前的 CQRS 订单查询返回 404。若支付前已投影过，支付后的 CQRS
查询仍返回旧快照。调用显式投影端点后，`CatalogOrderView.rebuild` 在同一租户和订单号的 `compute`
中重新读取已提交订单并替换快照，随后才能读到新金额和状态。[读写入口](ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java) · [视图重建和查询](ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/projection/CatalogOrderView.java)

重启会丢失进程内视图，保留下来的四表订单可以再次投影。这里既不订阅支付事件自动刷新，也没有从 EventStore
回放的步骤。修改支付事件监听器不能解决“已支付但 CQRS 仍显示待支付”。应先确认该租户、该订单在提交后是否重新投影。

## 维护时把改动放在哪里

- 成交金额、状态转换、同金额重试的结果对所有宿主生效，先定位领域模型。事务范围、事件何时发布看应用服务，租户 SQL、行锁和提交看
  JDBC 模块。新宿主复用 `CatalogEndpoints` 与共享执行器，集中处理本框架的入参、调度、权限和响应写回。
- 同一订单仅在某个宿主返回异常，先比较原生路由、权限名、租户来源、付款键是否真正交给四参入口，以及该宿主注入的是 `CatalogApi`
  还是 `CatalogCqrs`
  。线程切换后丢失身份应追宿主的请求作用域和清理回调。[Web 请求边界](../ddd4j-web/AGENTS.md) · [主体与认证后端](../ddd4j-auth/AGENTS.md)
- 现有验证分工与上述边界一致。`CatalogTradeTest` 的 MySQL 用例观察事务回滚、支付重试和提交后事件。`CatalogArchitectureTest`
  检查分层依赖。宿主认证驱动观察鉴权与清理。`check_catalog_trade.py` 是面向已启动服务的 HTTP
  探针，会在独立演示租户写商品和订单，可分别观察普通读与显式投影前后的结果。启动服务和使用专用数据库的步骤见运行说明。[交易用例](ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java) · [架构用例](ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java) · [HTTP 探针](scripts/check_catalog_trade.py) · [运行说明](README.md)
