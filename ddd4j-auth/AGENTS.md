# ddd4j-auth 主体、认证与授权

取消订单时，认证后端先确定本次请求代表谁。订单接口再提出所需的权限，由授权实现判断这个人能否执行取消操作。领域和应用代码通过
Core 的 `Subject` 使用这些能力。runtime 负责把正确的提供器接进容器，Web
适配器或原生过滤器负责让身份只在本次请求的执行范围内可见。[Core 主体契约](../ddd4j-core/src/main/java/io/ddd4j/core/subject/Subject.java) · [订单授权入口](../ddd4j-samples/ddd4j-sample-dropwizard-satoken/src/main/java/io/ddd4j/sample/dropwizard/satoken/CatalogTradeResource.java)

`ddd4j-auth` 是 Maven 聚合 POM。当前分支的五个子工件包括三个认证引擎适配器、一个 Spring 注册与异常分派模块和一个软件许可证模块。应用选用具体工件，并在对应
runtime 中接入认证后端、声明受保护的路由。[子模块清单](pom.xml)

## 从哪里取得当前主体

`SubjectProvider` 是查找入口，`Subject` 提供登录、会话与权限操作，`AuthPrincipal` 是认证后读出的身份数据。容器可以长期持有
provider。需要授权的业务调用应在自己的执行作用域内取得当前主体。[SubjectProvider](../ddd4j-core/src/main/java/io/ddd4j/core/subject/SubjectProvider.java) · [AuthPrincipal](../ddd4j-core/src/main/java/io/ddd4j/core/auth/AuthPrincipal.java)

| 入口                                | 当前源码的查找顺序                                                                                                                                                                                | 对接含义                                                                                                                                                                                                                                                                                                                                                                                 |
|-------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `SubjectKit.getSubject()`           | 先取 `ThreadContext.getSubject()`。没有绑定时，按 `SpiKeys.SUBJECT_PROVIDER` 先查线程上下文、再查全局 `BaseContext`，最后回退到 `SubjectKit.subjectProvider`，调用选中 provider 的 `getSubject()` | 无 provider 时抛 `IllegalStateException`。已注册的 provider 也可以返回空主体，例如 Core 的匿名提供器。能取到一个 Subject 对象只说明能访问该后端，是否已登录还要看 `isAuthenticated()` 或 principal。[SubjectKit](../ddd4j-core/src/main/java/io/ddd4j/core/util/SubjectKit.java) · [Contexts](../ddd4j-core/src/main/java/io/ddd4j/core/context/Contexts.java)                           |
| `SubjectKit.getSubject(realm)`      | 直接查活动 provider 并调用其 `getSubject(realm)`，门面不先返回无参路径上的线程主体                                                                                                                | realm 是否生效由 provider 决定。Sa-Token 将它传给指定账号体系的 `StpLogic`。Shiro 的 Realm 由原生 `SecurityManager` 配置。未重写此重载的 provider 沿用无参行为。[Sa-Token provider](ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/subject/SaTokenSubjectProvider.java) · [Shiro provider](ddd4j-auth-shiro/src/main/java/io/ddd4j/auth/shiro/subject/ShiroSubjectProvider.java) |
| Web 的 `BearerSubjectAuthenticator` | 从 `Contexts` 取 provider，调用 `provider.getSubject() → subject.verify(token)`。成功后保留 principal 和本次请求要绑定的 Subject。支持 `TokenScopedSubject` 的后端会再调用 `forToken(token)`      | 这条入口没有静态 provider 回退。只调用 `SubjectKit.register` 可能让业务门面可用，Web 仍找不到 provider。应检查 runtime 是否发布了同一个 SPI。[Bearer 认证器](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/auth/BearerSubjectAuthenticator.java)                                                                                                                           |

## 三个认证引擎各自保证什么

| 子模块                                                                                                       | 谁建立、验证身份                                                                                                                                                                                                                                                                                                                                                                           | 谁判断角色和权限                                                                                                                                                                                                                                                                                                                                    |
|--------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [ddd4j-auth-satoken](ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/subject/SaTokenSubject.java)     | `login(AuthRequest)` 接受应用已确认的登录标识，用选定的 `StpLogic` 建立会话并保存传入的 principal。Session 模式的 `verify(token)` 根据服务端令牌映射找回账号，再取账号会话中的 principal。DDD4J 的 JWT Simple 模式还校验签名、账号体系、签发方及受众，并核对服务端映射。撤销后映射失效，验证返回空                                                                                         | DDD4J 的 `isPermitted/hasRole` 从 `SubjectDataProvider` 取清单，由 `SubjectStrategy.hasElement` 匹配。原生 Sa-Token 检查则走自己的 `StpInterface`。装配 `SaTokenSubjectDataBridge` 后，可按 loginType 与 loginId 读取同一套业务权限数据。[原生授权桥](ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/subject/SaTokenSubjectDataBridge.java) |
| [ddd4j-auth-shiro](ddd4j-auth-shiro/src/main/java/io/ddd4j/auth/shiro/subject/ShiroSubject.java)             | `login` 将登录标识和 `AuthRequest.extra` 中的 credential 交给原生 `Subject.login`，由配置的 Realm 认证，成功后保存 principal 并返回会话 ID。后续请求由宿主恢复 Shiro Subject。适配器从 `SecurityUtils.getSubject()` 读取已认证身份。`verify(token)` 返回当前 principal，没有独立解析传入令牌的步骤                                                                                         | `isPermitted/hasRole` 委派给当前 Shiro Subject，由原生授权链和 Realm 决定。带 loginId 的权限重载仍按当前 Subject 判断，不能当作查询另一账号权限的 API。退出登录调用原生 logout。请求结束只恢复这次绑定                                                                                                                                              |
| [ddd4j-auth-security](ddd4j-auth-security/src/main/java/io/ddd4j/auth/security/subject/SecuritySubject.java) | Spring Security 过滤链及其认证组件负责验证凭证、建立 `Authentication`。适配器从 `SecurityContextHolder` 读取它，排除匿名和未认证状态，并将 principal 或 `AuthUserDetails` 转为 `AuthPrincipal`。适配器自己的 `login` 直接写入上下文、返回登录标识，不调用 `AuthenticationManager.authenticate`。`verify(token)` 和 `getPrincipalByToken` 均读取当前身份，`logout` 清理当前 SecurityContext | DDD4J 的 `hasRole/isPermitted` 使用 `SubjectDataProvider + SubjectStrategy`。适配普通 Spring principal 时可以从 `ROLE_` authorities 构造身份中的角色字段。DDD4J 权限检查仍取业务数据源的清单。Spring Security 原生 URL 或方法授权由应用自己的安全配置决定                                                                                           |

因此，选择通用 Bearer 路径时，要确认后端能验证 **本次传入的凭证**。Sa-Token 实现主动查验该 token。Shiro 和 Spring Security
实现依赖宿主先认证并建立属于本次请求的原生上下文。对后两者，接入点应追到实际的 Shiro 过滤器、Realm 或 Spring Security
过滤链，仅看到 `verify` 返回 principal 无法证明请求头已经过认证。

**角色和权限数据由应用提供。** Core 的默认 `SubjectDataProvider` 返回空角色、空权限，默认 `SubjectStrategy.hasElement` 是
`List.contains`。在 Javalin/Sa-Token 样例中，`RbacService.login` 验证业务用户、构造 principal，再调用 `SubjectKit.login`
。后续调用 `SubjectKit.hasPermission` 时，适配器向已注册的数据源取该用户的权限码，接口据返回结果放行或拒绝。Shiro 路径要追
Realm 的授权数据，不能用更换 Core 数据源来改变 Shiro
的判断。[默认数据源](../ddd4j-core/src/main/java/io/ddd4j/core/subject/SubjectDataProvider.java) · [默认匹配策略](../ddd4j-core/src/main/java/io/ddd4j/core/subject/SubjectStrategy.java) · [业务 RBAC 实现](../ddd4j-samples/ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/rbac/application/RbacService.java)

Sa-Token 的原生装配和数据权限分别有专门入口。`config` 管理 Session/JWT 配置和原生组件的安装、恢复。`annotation/handler`
承接不同账号体系、内部 API 权限和混合登录检查。显式选用 `SaTokenDataSubjectProvider` 时，数据身份保存在各 token 自己的会话中。
`SaTokenDataIdentity.bindCurrentRequest/current` 取得并复核可信的租户、应用、用户，`requireMatchingTargets` 检查请求声明的目标是否一致，
`permits` 判断指定范围。HTTP 头只是待核对的目标，SQL 行过滤仍由数据访问层接入。当前 POM 没有单独的 `ddd4j-auth-datascope`
子模块。[原生组件生命周期](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/config/SaTokenRuntimeRegistration.java) · [令牌级主体](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/subject/SaTokenDataSubjectProvider.java) · [数据身份](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/subject/SaTokenDataIdentity.java)

## 一次 HTTP 请求如何绑定、使用和释放身份

```mermaid
flowchart TD
    A["请求到达"] --> B{"该路由使用哪条认证路径"}
    B -->|通用 Bearer| C["WebRequestLifecycle 按策略取凭证"]
    C --> D["Contexts 取 provider，再调用 Subject.verify"]
    B -->|原生认证| E["宿主过滤器或拦截器恢复原生身份"]
    D -->|需要身份且验证失败| F["拒绝请求"]
    D -->|验证成功| G["在本次执行作用域内使用主体"]
    E --> G
    G --> H{"受保护操作要求的权限是否具备"}
    H -->|具备| I["执行业务用例"]
    H -->|缺少| J["拒绝业务操作"]
    F --> K["关闭已打开的作用域"]
    I --> K
    J --> K
```

1. **路由选择认证方式。** 公共 Web 入口通过 `WebAccessPolicy` 选择模式。`DISABLED` 跳过公共认证，路由仍可由原生过滤器保护。
   `OPTIONAL` 在没有可解析的 Bearer 时继续，提供了可解析的令牌则必须验证。`REQUIRED` 缺少 Bearer、找不到 provider
   或主体、验证返回空时都返回 401。这一步不检查 `order:cancel`
   等业务权限。[请求生命周期](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebRequestLifecycle.java) · [Bearer 解析](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/auth/BearerTokenResolver.java)
2. **同步入口绑定到本次请求。** `WebContextScope.open` 保存原线程资源和 MDC，解除前一次 Subject 绑定，再写入本次请求上下文。
   `SynchronousWebRequestSession.open` 验证成功后执行 `ThreadContext.bind(authentication.subject())`，初始化中发生运行时异常会关闭已打开的
   scope。正常结束或业务失败都由拥有该 scope
   的宿主完成恢复。嵌套调用结束后外层身份应重新可见。[WebContextScope](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebContextScope.java) · [同步会话](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/SynchronousWebRequestSession.java)
3. **业务入口决定所需权限。** Dropwizard/Sa-Token 订单资源是完整例子。`CatalogResource` 在调用业务前执行
   `authorize(method)`。子类先检查 `SubjectKit.getSubject().isAuthenticated()`，再把查询、取消、其他写操作分别映射为
   `order:read`、`order:cancel`、`order:write`。未认证抛 `NotAuthorizedException`，已认证但缺权限抛 `ForbiddenException`
   。权限码来自 API
   对业务动作的定义，判断结果来自所选主体后端。[资源调用点](../ddd4j-samples/ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogResource.java) · [权限映射](../ddd4j-samples/ddd4j-sample-dropwizard-satoken/src/main/java/io/ddd4j/sample/dropwizard/satoken/CatalogTradeResource.java)
4. **请求收尾与用户登出有不同的所有者。** 过滤器、拦截器或异步回调退出时恢复自己安装的 DDD4J
   和原生上下文，释放当前执行线程。会话仍按后端策略有效。只有显式登出、撤销或超时才应改变跨请求的登录状态。DDD4J 的
   `ThreadContext`、Shiro 的同名类、Sa-Token 的请求上下文及 Spring Security 的 `SecurityContextHolder`
   各有所有者，关闭其中一个不能代替其他层的恢复。[线程作用域](../ddd4j-core/src/main/java/io/ddd4j/core/context/ThreadContext.java) · [同时恢复两层上下文的样例](../ddd4j-samples/ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycle.java)

## 七种 runtime 实际接入在哪一层

七种宿主都提供 Sa-Token 和 Shiro 订单样例。runtime 的默认 provider 与样例显式选择的认证后端可能不同，保护路由的规则在应用的过滤器、拦截器或资源方法中。

| 宿主                | runtime 怎样提供主体                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | 请求在哪验证和清理                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
|---------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Spring**          | `SpringContextBridge` 在容器刷新时优先选用 `SubjectProvider` Bean。只有 Subject Bean 时，`SpringSubjectProvider` 先读线程绑定，再向容器取 Subject。桥接器在 SPI 发布 provider，并登记可用的静态 provider、数据源。容器销毁时撤回自己安装的项。[容器桥](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/context/SpringContextBridge.java) · [注册与恢复](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/subject/SpringSubjectRegistration.java)                                                     | Sa-Token 订单样例的 MVC 拦截器调用 `StpUtil.checkLogin/checkPermission`。Shiro 样例先用 Servlet Shiro 过滤器建立原生 Subject，再由 MVC 拦截器检查认证与权限。采用公共 WebMVC 路径时，`Ddd4jWebMvcInterceptor` 在 `preHandle` 绑定、在 `afterCompletion` 释放。[Sa-Token 样例](../ddd4j-samples/ddd4j-sample-spring-satoken/src/main/java/io/ddd4j/sample/spring/satoken/SaTokenConfiguration.java) · [Shiro 样例](../ddd4j-samples/ddd4j-sample-spring-shiro/src/main/java/io/ddd4j/sample/spring/shiro/ShiroConfiguration.java) · [公共 MVC 入口](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptor.java) |
| **Guice / Javalin** | Guice 是运行时，Javalin 提供 HTTP。`GuiceSubjectProvider` 优先读线程主体，再查询 Injector 中已存在的 `Subject` 绑定。缺绑定时返回空。`Ddd4jGuiceRuntime` 管理 SPI 注册。[Guice provider](../ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/subject/GuiceSubjectProvider.java) · [运行时](../ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/Ddd4jGuiceRuntime.java)                                                                                                                                          | Sa-Token 样例显式绑定 `Subject.class → SaTokenSubject`，`NativeAuthLifecycle.attach` 安装应用 provider 和权限数据源。Servlet Filter 包住请求，设置原生上下文与 DDD4J 主体，在 `finally` 恢复。订单路由用 `before` 检查登录、用 `beforeMatched` 检查权限。Shiro 样例在同一位置绑定和恢复自己的原生 Subject。[应用装配](../ddd4j-samples/ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/JavalinSaTokenApplication.java) · [Shiro 生命周期](../ddd4j-samples/ddd4j-sample-javalin-shiro/src/main/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycle.java)                                                          |
| **Quarkus**         | CDI 启动时 `DddContextInitializer` 取得运行时所需服务并发布 SPI，停止时关闭。默认 Bean `QuarkusSubjectProvider` 先看线程，再从 `Instance<Subject>` 取唯一候选，缺失或歧义时返回空。[CDI 生命周期](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/context/DddContextInitializer.java) · [默认 provider](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/subject/QuarkusSubjectProvider.java)                                                                                                    | 两个样例各自提供具体 Subject 和 JAX-RS 请求过滤器以恢复原生身份、保护订单入口。响应过滤器和 RESTEasy Reactive 完成回调负责收尾，按当前绑定是否仍由本次请求持有来恢复前值。[Sa-Token 请求过滤器](../ddd4j-samples/ddd4j-sample-quarkus-satoken/src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRequestFilter.java) · [Shiro 请求过滤器](../ddd4j-samples/ddd4j-sample-quarkus-shiro/src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRequestFilter.java)                                                                                                                                                                      |
| **Helidon**         | CDI 扩展在部署完成后优先取应用 provider。缺省时 `HelidonSubjectProvider` 按线程主体、CDI Subject、内存后端的次序解析。对于 `@Dependent` Subject，扩展用请求作用域包装并释放实例。容器关闭时停止 runtime。[CDI 扩展](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java) · [默认 provider](../ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/subject/HelidonSubjectProvider.java) | 原生样例由 `OrderBeans` 提供后端，`NativeAuthFilter` 包住 JAX-RS 请求。Shiro 样例绑定原生 SecurityManager 和 Subject，资源检查权限，响应过滤器及 Jersey `FINISHED` 事件恢复已持有的绑定。[显式 provider](../ddd4j-samples/ddd4j-sample-helidon-shiro/src/main/java/io/ddd4j/sample/helidon/shiro/OrderBeans.java) · [原生过滤器](../ddd4j-samples/ddd4j-sample-helidon-shiro/src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuthFilter.java)                                                                                                                                                                                                 |
| **Dropwizard**      | `Ddd4jBundle.run` 优先使用构造时传入的 provider，否则把内存后端交给 `DropwizardSubjectProvider`。后者先读线程主体。装配好的 runtime 交给 Dropwizard 的 Managed 生命周期。[Bundle](../ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java) · [默认 provider](../ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/subject/DropwizardSubjectProvider.java)                                                                                                                       | 原生样例给 Bundle 传入后端 provider，另装 Servlet `NativeRequestFilter`。它用 `NativeScope` 包住 `chain.doFilter`，进入 Jersey 资源后才按操作检查权限，退出过滤链时恢复原生上下文。[应用接线](../ddd4j-samples/ddd4j-sample-dropwizard-satoken/src/main/java/io/ddd4j/sample/dropwizard/satoken/DropwizardSaTokenApplication.java) · [请求过滤器](../ddd4j-samples/ddd4j-sample-dropwizard-satoken/src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeRequestFilter.java)                                                                                                                                                                   |
| **Micronaut**       | `MicronautSubjectFactory` 只在缺少应用 provider 时创建默认实现。它优先读线程主体，再从 `BeanContext` 查找 Subject，最后使用内存后端。runtime 销毁时关闭注册。[条件工厂](../ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/subject/MicronautSubjectFactory.java) · [默认 provider](../ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/subject/MicronautSubjectProvider.java)                                                                                                                  | 原生样例显式提供 provider，将本次 `NativeContext` 加入 `MutablePropagatedContext`，在实际执行线程上安装和恢复后端上下文。公共 Web 链相应使用 `Ddd4jMicronautContext.updateThreadContext/restoreThreadContext` 绑定并恢复 DDD4J 主体。[原生过滤器](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-satoken/src/main/java/io/ddd4j/sample/micronaut/satoken/NativeAuthFilter.java) · [公共上下文传播](../ddd4j-web/ddd4j-web-micronaut/src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautContext.java)                                                                    |
| **Vert.x**          | `Ddd4jVertxRuntime.create` 将内存后端交给 `VertxSubjectProvider`，按线程主体、后端的次序查找。要换后端可走接受 `SubjectProvider` 的构造器。runtime 在 start/close 管理注册。[运行时工厂](../ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java) · [provider](../ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/subject/VertxSubjectProvider.java)                                                                                                                                        | 公共 Web 适配把认证结果放在 `RoutingContext`，`Ddd4jVertxContext.executeBlocking` 在工作线程开 scope 并绑定。原生 Shiro/Sa-Token 样例则自行注册 provider，关闭公共 Bearer，在工作线程内同时打开 `WebContextScope` 和 `NativeScope`，做登录、权限检查后退出两层作用域。[公共工作线程入口](../ddd4j-web/ddd4j-web-vertx/src/main/java/io/ddd4j/web/vertx/Ddd4jVertxContext.java) · [原生 Shiro 路由](../ddd4j-samples/ddd4j-sample-vertx-shiro/src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java)                                                                                                                              |

**线程切换要沿实际载体读取主体。** Spring WebFlux 把已认证的 Subject 写入下游 Reactor Context。响应式代码用
`Ddd4jWebFluxContext.currentSubject()` 读取，调用依赖 `SubjectKit` 的同步代码用 `withRequestContext`
临时绑定并在返回时恢复。Micronaut 和 Vert.x 的对应载体见上表。对于使用 Core 内存主体的宿主，标记为 Web 请求且尚无绑定时，
`InMemorySubjectProvider` 会创建并绑定匿名 token 视图，Bearer 验证后才使用对应 token
的主体。后台任务和另一个订阅不能靠碰巧复用同一线程来继承请求身份。[WebFlux 过滤器](../ddd4j-web/ddd4j-web-webflux/src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxFilter.java) · [Reactor 上下文入口](../ddd4j-web/ddd4j-web-webflux/src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxContext.java) · [内存 provider](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-core/src/main/java/io/ddd4j/core/subject/memory/InMemorySubjectProvider.java)

## Spring 桥接与软件许可证的边界

**`ddd4j-auth-spring` 负责注册和异常分派。** `AuthSpringConfiguration` 提供的 `SubjectRegistrar` 是
BeanPostProcessor，每遇一个初始化完成的 `SubjectProvider` Bean 就调用 `SubjectKit.register`
。其职责只到静态注册，自身没有销毁回调，也不按请求选择后端。生命周期完整的 SPI 注册由上表中的 runtime 桥维护。独立的
`ddd4j-boot-auth-*` 工件可以按原生类路径、缺失 Bean 等条件装配具体后端。排查多容器关闭或多个 provider 时，要看究竟是哪条路径写了哪个注册项。
`SpiRegistrationScope` 撤回自己仍持有的绑定，Helidon、Dropwizard、Micronaut 与 Vert.x 的运行时还用
`SubjectKitRegistrationScope` 恢复原先的静态 provider。这是容器关闭时的动作，每次 HTTP
请求只关闭自己的请求作用域。[Spring 配置](ddd4j-auth-spring/src/main/java/io/ddd4j/auth/spring/AuthSpringConfiguration.java) · [SubjectRegistrar](ddd4j-auth-spring/src/main/java/io/ddd4j/auth/spring/SubjectRegistrar.java) · [SPI 注册作用域](../ddd4j-core/src/main/java/io/ddd4j/core/context/SpiRegistrationScope.java) · [静态 provider 作用域](../ddd4j-core/src/main/java/io/ddd4j/core/util/SubjectKitRegistrationScope.java)

**HTTP 状态取决于实际接手异常的处理器。** 在 Spring MVC 分派到对应 advice 时，`SaTokenExceptionHandler` 将 Core 认证异常映射到
401、授权异常映射到 403，但它处理的原生 `SaTokenException` 统一返回 401 并保留原生业务码。`ShiroExceptionHandler` 将未认证映射到
401，将锁定、无权限映射到 403。`SecurityExceptionHandler` 处理 `AccessDeniedException` 时还要看当前是否匿名或未认证，再选
401 或
403。原生过滤器提前终止请求时，应追过滤器实际写出的响应。[Sa-Token advice](ddd4j-auth-spring/src/main/java/io/ddd4j/auth/spring/satoken/SaTokenExceptionHandler.java) · [Shiro advice](ddd4j-auth-spring/src/main/java/io/ddd4j/auth/spring/shiro/ShiroExceptionHandler.java) · [Security advice](ddd4j-auth-security/src/main/java/io/ddd4j/auth/security/handler/SecurityExceptionHandler.java)

**`ddd4j-auth-license` 校验软件使用许可。** `LicenseCreator.generateLicense` 签发许可证。消费端配置启用后，Spring 在 Bean
初始化时调用 `LicenseVerify.installLicense`，销毁时调用 `unInstallLicense`。`CustomLicenseManager` 签发 V4，并兼容已签发的
V1。安装失败会记录失败状态，后续 `verify()` 返回 false。应用必须在需要许可的功能入口消费这个结果。这条路径中的 subject
是许可证主题，与当前 HTTP
用户、角色及订单权限无关。[签发入口](ddd4j-auth-license/src/main/java/io/ddd4j/auth/license/creator/LicenseCreator.java) · [安装与卸载](ddd4j-auth-license/src/main/java/io/ddd4j/auth/license/DefaultLicenseAutoConfiguration.java) · [运行时验证](ddd4j-auth-license/src/main/java/io/ddd4j/auth/license/LicenseVerify.java) · [许可证管理器](ddd4j-auth-license/src/main/java/io/ddd4j/auth/license/manager/CustomLicenseManager.java)
