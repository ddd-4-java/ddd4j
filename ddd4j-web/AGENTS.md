# ddd4j-web 开发指南

同一个订单支付请求，到达 Spring MVC 时是一组 Servlet 请求头，到达 Vert.x 时是一个 `RoutingContext`。订单应用只需要租户、订单号、金额和当前主体。
`ddd4j-web` 负责在两者之间建立边界。宿主读取 HTTP 输入，Web Core
统一解释请求身份、访问策略和幂等键，适配器再用服务器真实的结束信号结算请求。业务命令、权限规则和订单事务各有自己的所有者。

## 模块怎样配合

[父 POM](pom.xml) 聚合十个工件。`ddd4j-web-core` 提供与服务器无关的请求模型和策略。`ddd4j-web-testkit` 让各宿主用同一组
HTTP 请求断言这些策略的外部表现。其余八个工件承担七种 runtime 的 HTTP 接入。Guice 对应 Javalin，Spring 有 MVC 与 WebFlux
两个入口，Quarkus、Micronaut、Vert.x、Helidon、Dropwizard 各有一个。选择入口取决于应用用哪个服务器收请求。runtime 负责容器启动、SPI
注册和停机，Web 适配器负责单次 HTTP 交换。例如 Dropwizard 样例分别安装 `Ddd4jBundle` 和
`Ddd4jDropwizardWebBundle`。[Dropwizard 应用入口](../ddd4j-samples/ddd4j-sample-dropwizard/src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderApplication.java)

```mermaid
flowchart TD
    A[原生请求] --> B[适配器读取方法、路径、头和连接地址]
    B --> C[WebRequestContextFactory 创建请求上下文]
    C --> D[WebRequestLifecycle 按路径决定是否认证]
    D -->|需要验证 Bearer| E[SubjectProvider 提供 Subject 并验证令牌]
    D -->|允许匿名| F[适配器传递请求和可选主体]
    E -->|通过| F
    E -->|拒绝| X[异常映射器写 HTTP 状态与响应体]
    F --> G[WebIdempotencyLifecycle 按需申请租约]
    G -->|重复| X
    G -->|已取得、未配置或应用接管| H[路由调用应用服务或命令总线]
    H -->|返回结果| I[宿主写响应]
    H -->|抛出异常| X
    I --> J[宿主在结束回调结算已取得的租约]
    X --> J
    J --> K[按宿主执行模型恢复作用域或移除请求状态]
```

图中的箭头表示职责顺序。认证阶段就可能短路，此时只需归还已经取得的资源。同步适配器可以持有线程作用域直到响应回调，响应式适配器要把请求状态保存在请求或订阅上，到实际执行同步代码时再安装线程作用域。

## 公共请求链

1. **把原生输入收拢到一个请求对象。** 适配器构造 `WebRequestData`，将原生方法、路径、语言、连接地址和请求头交给
   `WebRequestContextFactory.create`。工厂沿用去除首尾空白的 `X-Request-Id`，缺省则生成 UUID。`WebRequestContext` 在
   `X-Trace-Id` 为空时沿用请求 ID。默认客户端地址来自连接对端，只有显式启用可信转发策略后才采用代理头。`preferredLocale` 按
   `Accept-Language` 的权重选取语言，适配器也可传入 Servlet 已解析的
   Locale。向响应写回关联标识由各宿主负责。[请求工厂](ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebRequestContextFactory.java) · [请求模型](ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebRequestContext.java)
2. **给当前执行线程安装有边界的上下文。** `WebContextScope.open` 保存原 `ThreadContext` 和日志
   MDC，先解绑旧主体，再放入本次请求的租户、语言、Authorization、客户端地址、方法和路径。MDC 只带请求 ID、跟踪 ID 和租户。`close`
   恢复进入前的线程状态和 MDC，嵌套调用也能回到外层。匿名请求同样要开作用域，否则线程复用时可能读到上次的主体。请求结束只归还本次绑定，应用级
   SPI 的注销由 runtime
   停机流程负责。[WebContextScope](ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebContextScope.java)
3. **先按路径决定是否验令牌，再交给认证后端。** `PathWebAccessPolicy` 对公开路径返回 `DISABLED`，其余路径走配置的默认模式。
   `DISABLED` 跳过验证。`OPTIONAL` 允许请求没有可解析的 Bearer，一旦解析出令牌仍须验证。`REQUIRED` 缺少可解析的 Bearer 返回
   401。实际验证链为
   `WebRequestLifecycle.authenticate → BearerSubjectAuthenticator → Contexts.get(SpiKeys.SUBJECT_PROVIDER) → provider.getSubject() → subject.verify(token)`
   。找不到 provider、主体为空或验证返回空主体信息，均按 401 处理。后端实现 `TokenScopedSubject` 时，认证器返回
   `forToken(token)`
   所得的请求主体，宿主负责绑定或传播它。[访问策略](ddd4j-web-core/src/main/java/io/ddd4j/web/core/auth/PathWebAccessPolicy.java) · [认证入口](ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebRequestLifecycle.java) · [Bearer 验证链](ddd4j-web-core/src/main/java/io/ddd4j/web/core/auth/BearerSubjectAuthenticator.java)
4. **在用到权限的地方授权。** Bearer 验证回答“谁在请求”。“该主体能否执行这个操作”由应用的鉴权规则或所选安全框架决定。例如
   Spring Shiro 订单样例在原生拦截器中调用 `subject.checkPermission(permission)`。`X-Tenant-Id`
   是传给下游的请求数据，租户访问权仍需相应的授权规则判断。添加角色、权限或数据范围约束时，沿实际的应用入口找检查点。[Shiro 样例授权](../ddd4j-samples/ddd4j-sample-spring-shiro/src/main/java/io/ddd4j/sample/spring/shiro/adapter/web/auth/OrderAccessInterceptor.java) · [认证子模块职责](../ddd4j-auth/AGENTS.md)
5. **让宿主报告结果。** Quarkus、Helidon、Dropwizard 复用 `SynchronousWebRequestSession.open`
   依次开启作用域、认证、绑定主体和申请可选租约。开启期间抛出运行时异常会先恢复作用域。宿主调用 `complete(true)` 才标记幂等完成，
   `complete(false)` 或直接 `close()`
   释放尚未完成的租约并恢复上下文。其余入口直接组合这些组件，各自的成功条件见下表。[同步请求会话](ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/SynchronousWebRequestSession.java)

## HTTP 幂等与订单事务分别保证什么

配置了 `WebIdempotencyLifecycle` 的入口，在认证之后读取 `Idempotency-Key`。空键直接放行，具体接口可以另行要求必填。有键时先查询通过
`ServiceLoader` 加载的 `ApplicationIdempotencyPolicy`。任一策略的 `handles(context)` 命中就交给应用处理。其余请求按
**租户、HTTP 方法、路径、去除首尾空白的键** 申请租约，默认 TTL 为五分钟。这个键不含主体、查询参数或请求体摘要。同一个存储键仍被占用时抛出
409，适配器据此写出冲突响应。[公共幂等生命周期](ddd4j-web-core/src/main/java/io/ddd4j/web/core/idempotency/WebIdempotencyLifecycle.java)

默认缓存守卫需要应用已注册支持 `CasCache` 的命名缓存，默认名为 `ddd4j-web-idempotency`。`acquireLease` 以 `putIfAbsent`
写入带所有者标识的 `PROCESSING` 记录并设置过期时间。成功时按该标识条件替换为 `COMPLETED`
并续期，失败或取消时按同一标识条件删除。这样旧请求的迟到回调无法清除新持有者的租约。处理中的重复请求和完成后 TTL 内的重复请求都得到
409。缓存只保存占用状态，响应正文由应用生成。多实例部署的去重范围取决于这些实例是否使用同一个缓存后端。[CacheIdempotencyGuard](ddd4j-web-core/src/main/java/io/ddd4j/web/core/idempotency/CacheIdempotencyGuard.java) · [Micronaut 样例的缓存注册](../ddd4j-samples/ddd4j-sample-micronaut/src/main/java/io/ddd4j/sample/micronaut/MicronautSampleIdempotencyCache.java)

订单支付展示了为什么需要允许应用接管。`CatalogPaymentIdempotencyPolicy` 只匹配 POST 的 `/api/orders/{orderNo}/payment` 和
`/orders/catalog/orders/{orderNo}/payment`，允许部署路径前缀。应用通过 SPI 服务文件公布策略，Web Core
无需依赖订单模块。实际链路如下。[支付匹配规则](../ddd4j-samples/ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/idempotency/CatalogPaymentIdempotencyPolicy.java) · [SPI 声明](../ddd4j-samples/ddd4j-sample-adapter-http/src/main/resources/META-INF/services/io.ddd4j.web.core.idempotency.ApplicationIdempotencyPolicy)

- HTTP 入口把键交给 `CatalogEndpoints.confirmPayment`。空键返回
  400，有键则将租户、订单号和金额交给命令总线。键用于入口校验，领域判重依据是订单的持久化状态与实付金额。[HTTP 入口](../ddd4j-samples/ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java) · [命令分派](../ddd4j-samples/ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)
- `CatalogCommands → CatalogService.confirmPayment → change` 在租户事务中调用 `lockByOrderNo`，再执行
  `TradeOrder.confirmPayment`。已确认且金额相同的订单返回原对象，服务跳过更新和新事件。金额或状态冲突由领域对象拒绝。首次有效确认才更新订单，事务返回后服务发布收集到的事件。若
  HTTP 层提前对这类重试统一返回
  409，调用方就拿不到已确认的支付结果。[命令执行器](../ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java) · [事务边界](../ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) · [订单状态转换](../ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/model/TradeOrder.java)

## 异常在哪里变成 HTTP 响应

公共入口是 `DefaultWebExceptionTranslator.translate(Throwable) → WebError`。适配器把 `WebError.status()` 写为 HTTP 状态，并用
`WebError.toResponse()` 将业务码、消息和数据写入 `R` 响应体。这两个码可以不同。原生异常由了解该服务器的适配器先提取协议语义，例如
Helidon 的 mapper 对 JAX-RS 405 从原响应复制 `Allow` 头。响应已提交时，WebFlux 的全局处理器继续传播异常，无法再写第二份
JSON。[公共翻译器](ddd4j-web-core/src/main/java/io/ddd4j/web/core/error/DefaultWebExceptionTranslator.java) · [WebError](ddd4j-web-core/src/main/java/io/ddd4j/web/core/error/WebError.java) · [Helidon mapper](ddd4j-web-helidon/src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonExceptionMapper.java) · [WebFlux 错误出口](ddd4j-web-webflux/src/main/java/io/ddd4j/web/webflux/error/GlobalErrorWebExceptionHandler.java)

| 输入                                                                        | 默认翻译结果                                                                     |
|-----------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| `WebStatusException`                                                        | 保留显式 HTTP 状态、业务码、消息和数据                                           |
| `AuthenticationException` / `AuthorizationException` 或 `SecurityException` | 认证失败 401，授权失败 403                                                       |
| `ParamException`、`ValidateException`、`IllegalArgumentException`           | 400                                                                              |
| `NoSuchElementException`                                                    | 404                                                                              |
| `IdempotentException`、`IllegalStateException`                              | 409                                                                              |
| `BizRuntimeException`                                                       | 业务码在 400–599 时沿用作 HTTP 状态，其他值使用 HTTP 500，响应保留非空的原业务码 |
| 其他异常                                                                    | HTTP 500。默认翻译器保留非空异常消息，缺省消息为 `Internal Server Error`         |

跨宿主统一新的异常语义时，修改公共翻译器和共享契约。只有序列化方式、响应是否已提交、原生异常携带的头或状态这一类差异进入宿主
mapper。业务端点若主动返回自己的 `Reply`，就沿它的返回值追踪，例如支付缺键在 `CatalogEndpoints` 直接构造 400。

## 七种 runtime 的实际接线与清理

| runtime 与 Web 工件                  | 请求从哪里进入                                                                                                                                                                                  | 谁保存状态，何时结算                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
|--------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Guice · `ddd4j-web-javalin`          | `JavalinSample.start` 先启动 SPI 注册作用域，再在 `Javalin.create` 内显式调用 `Ddd4jJavalinWeb.configure` 安装 `before/after/exception`。业务路由另行注册。                                     | `before` 将含有 `WebContextScope` 的 `RequestState` 放入 Javalin 属性，绑定认证主体再申请可选租约。`after` 按状态 < 400 完成，异常处理器翻译错误并按失败关闭。默认构造器未安装幂等生命周期。[接线](../ddd4j-samples/ddd4j-sample-javalin/src/main/java/io/ddd4j/sample/javalin/JavalinSample.java) · [实现](ddd4j-web-javalin/src/main/java/io/ddd4j/web/javalin/Ddd4jJavalinWeb.java)                                                                                                                                                                                                             |
| Quarkus · `ddd4j-web-quarkus`        | 工件提供 Jandex 索引，RESTEasy 的 `@ServerRequestFilter` 和 `@ServerResponseFilter` 接入原生请求。样例 `GoodsResource` 继承 `TenantAwareResource`。                                             | 过滤器将公共上下文和同步会话存入 `ContainerRequestContext` 属性，响应侧按状态 < 400 完成并移除属性。这里注入的 Vert.x `RoutingContext` 用于取连接地址。`DefaultExceptionHandler` 保留 JAX-RS 异常状态。未配置标准访问策略且未启用旧 Bearer 开关时，`accessPolicy()` 返回 `DISABLED`。[过滤器](ddd4j-web-quarkus/src/main/java/io/ddd4j/web/quarkus/Ddd4jQuarkusWebFilter.java) · [配置](ddd4j-web-quarkus/src/main/java/io/ddd4j/web/quarkus/Ddd4jQuarkusWebConfiguration.java) · [资源](../ddd4j-samples/ddd4j-sample-quarkus/src/main/java/io/ddd4j/sample/quarkus/adapter/web/resource/GoodsResource.java) |
| Helidon MP · `ddd4j-web-helidon`     | `HelidonOrderApplication.getClasses` 列出请求过滤器、响应过滤器和异常 mapper。                                                                                                                  | 请求过滤器把同步会话放入 JAX-RS 请求属性。响应过滤器依次写关联头、按状态 < 400 完成、移除属性。写头失败会跳过后两步。当前这对过滤器在正常响应路径也未收尾请求侧开启的 OTel scope/span，排查跟踪残留要看两个过滤器。[应用注册](../ddd4j-samples/ddd4j-sample-helidon/src/main/java/io/ddd4j/sample/helidon/HelidonOrderApplication.java) · [请求](ddd4j-web-helidon/src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonRequestFilter.java) · [响应](ddd4j-web-helidon/src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonResponseFilter.java)                                                               |
| Dropwizard · `ddd4j-web-dropwizard`  | `Ddd4jDropwizardWebBundle.run` 向 Jersey 实例注册请求过滤器、响应过滤器和两个异常 mapper。                                                                                                      | 请求过滤器开同步会话。响应侧用 try-with-resources 包住写头和 `complete(status < 400)`，写头抛错仍会关闭会话。`finally` 移除请求属性并收尾跟踪。异常 mapper 保留 JAX-RS 状态和 405 的 `Allow`。[Web Bundle](ddd4j-web-dropwizard/src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardWebBundle.java) · [响应过滤器](ddd4j-web-dropwizard/src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardResponseFilter.java)                                                                                                                                                                                 |
| Micronaut · `ddd4j-web-micronaut`    | Micronaut 发现 `@ServerFilter`，其 `@RequestFilter` 在 `@ExecuteOn(BLOCKING)` 上认证，写入 `MutablePropagatedContext`，获取可选租约后调用 `continuation.proceed()`。                            | `Ddd4jMicronautContext.updateThreadContext/restoreThreadContext` 在实际执行线程绑定并恢复主体。`doOnNext` 写关联头，按状态 < 400 完成。下游抛错或取消时释放租约，异常由 `Ddd4jMicronautExceptionHandler` 写成 `HttpResponse`。[过滤器](ddd4j-web-micronaut/src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautWebFilter.java) · [传播上下文](ddd4j-web-micronaut/src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautContext.java)                                                                                                                                                                  |
| Vert.x · `ddd4j-web-vertx`           | 应用对 `Router` 显式调用 `Ddd4jVertxWeb.install`。`contextHandler` 建请求状态，`authenticationHandler` 在 worker 验证并申请租约，切回事件循环后才把主体和租约放入 `RoutingContext` 并放行业务。 | 同步业务通过 `Ddd4jVertxContext.executeBlocking` 在工作线程临时绑定上下文。`failureHandler` 翻译错误，`addEndHandler → finish` 在未标记失败且状态 < 400 时完成租约，其余释放。请求已结束才取得的租约会直接关闭。订单样例显式传空的 HTTP 幂等生命周期，支付键仍交给订单入口。[路由安装](../ddd4j-samples/ddd4j-sample-vertx/src/main/java/io/ddd4j/sample/vertx/adapter/web/route/VertxOrderRoutes.java) · [适配器](ddd4j-web-vertx/src/main/java/io/ddd4j/web/vertx/Ddd4jVertxWeb.java) · [工作线程桥接](ddd4j-web-vertx/src/main/java/io/ddd4j/web/vertx/Ddd4jVertxContext.java)                                    |
| Spring MVC · `ddd4j-web-webmvc`      | `DefaultWebMvcConfigurer.addInterceptors` 将 `Ddd4jWebMvcInterceptor` 注册到 `/**`。`preHandle` 写关联头、打开线程作用域、认证后绑定主体，再申请租约。                                          | 状态随 Servlet request 保存。`preHandle` 失败当场关闭，`afterCompletion` 仅在无异常且状态 < 400 时完成并恢复线程/MDC。`Ddd4jWebMvcExceptionHandler` 将公共错误写为 `ResponseEntity<R>`。这是该拦截器的同步回调链。[注册](ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/DefaultWebMvcConfigurer.java) · [拦截器](ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptor.java)                                                                                                                                                                                               |
| Spring WebFlux · `ddd4j-web-webflux` | `DefaultWebFluxConfiguration` 提供 `Ddd4jWebFluxFilter`。它在阻塞调度器上执行同步认证和租约申请，将请求和主体写入 Reactor Context，匿名请求移除继承的主体。                                     | `Ddd4jWebFluxContext.withRequestContext` 在调用同步代码时临时打开作用域。`Mono.usingWhen` 在下游正常完成时提交，错误或取消时释放，申请期间被取消也有迟到租约的回收逻辑。**下游正常完成并写出 4xx 仍走提交分支**，这里按订阅信号结算。[过滤器](ddd4j-web-webflux/src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxFilter.java) · [同步调用桥接](ddd4j-web-webflux/src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxContext.java)                                                                                                                                                                        |

[普通 Spring MVC 入口](../ddd4j-samples/ddd4j-sample-spring/AGENTS.md) 通过 [spring-mvc.xml](../ddd4j-samples/ddd4j-sample-spring/src/main/webapp/WEB-INF/spring-mvc.xml) 显式设置 `WebAccessPolicy.disabled()`，保留上下文和幂等处理。[响应式回归](../ddd4j-samples/ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/webflux/SampleReactiveConfiguration.java) 验证 WebFlux 过滤器，仅在测试中加载。两个 Spring 鉴权样例再用原生拦截器检查登录和权限。[Micronaut 样例配置](../ddd4j-samples/ddd4j-sample-micronaut/src/main/resources/application.yml) 选择 `OPTIONAL`，收到可解析的 Bearer 时仍会验证。排查凭据处理差异时要先确定请求命中的策略。

## 修改时如何定位

- **同样的请求在多个宿主表现不一致。**
  先比较实际安装的过滤器、访问模式、公开路径和命名缓存，再比较原生路径与方法被读成了什么。默认构造器、示例配置和应用显式传入的策略可以不同。只在某个宿主发生的主体串用、取消后仍返回
  409 或响应已提交，沿表中的保存位置和终止回调排查。
- **新增公共能力。** API 版本解析与分派策略属于 `core.version`。HTTP 头、路径版本和默认值由 `ApiVersionResolver`
  解析，宿主负责把结果接入自己的路由。`ReadinessEndpoint` 把就绪探针转换为 `/-/ready` 的 200 或 503，实际路由由宿主注册。
  `WebOtelSupport` 提供可选的跟踪操作，具体 span 与 scope
  的寿命跟随适配器回调。[版本解析](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/version/ApiVersionResolver.java) · [就绪语义](ddd4j-web-core/src/main/java/io/ddd4j/web/core/health/ReadinessEndpoint.java) · [跟踪支持](ddd4j-web-core/src/main/java/io/ddd4j/web/core/observability/WebOtelSupport.java)
- **界定一项变更需要哪些契约。** `ddd4j-web-testkit` 定义 `WebContractClient`、请求路径、响应视图和
  `AbstractWebContractTest`。八个适配器各自提供客户端，复用成功状态与响应体、错误状态与业务码、公开和受保护路由、请求标识和租户传播、跨请求隔离及重复键
  409 的断言，并用共享辅助方法核对语言权重。跨服务器可观察的行为改在这里。断连、切线程和取消与租约获取之间的竞态要落在对应宿主的专属用例。MVC
  的 MockMvc 与 Vert.x 的真实 HTTP server
  提供的证据层次也不同。[共享断言](ddd4j-web-testkit/src/main/java/io/ddd4j/web/testkit/AbstractWebContractTest.java) · [Vert.x 提前结束用例](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-vertx/src/test/java/io/ddd4j/web/vertx/Ddd4jVertxEarlyResponseTest.java)
