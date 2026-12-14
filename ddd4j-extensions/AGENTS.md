# ddd4j-extensions 开发指南

`ddd4j-extensions` 把七种可选能力分别发布。选择扩展时，先找出 **谁发起调用、结果归谁处理、资源何时释放**。例如，Web
过滤器知道一次请求何时结束，OTel 扩展知道怎样结束 span。MQ 投递器知道一条消息是否需要重试，OTel
观察器只接收它已经判定的结果。一张二维码的生成则可以由应用直接调用，整个过程无需命令总线或容器。[聚合 POM](pom.xml)

## 七个工件及其实际入口

| 工件                                                             | 它拥有的能力                                                                                                               | 在哪里接入                                                                                                                                                                                                                                                                                                                                                                               |
|------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [ddd4j-extension-excel](ddd4j-extension-excel/AGENTS.md)         | `ExcelKit` 统一工作簿导入、导出、多 sheet 和模板填充。行转换、批量回调、错误收集各有独立入口。                             | 应用可直接传流和表头类型。外部 Boot、Quarkus 的 `ExcelHttpKit` 把 HTTP 上传交给同一导入器。[ExcelKit](ddd4j-extension-excel/src/main/java/io/ddd4j/extension/excel/ExcelKit.java)                                                                                                                                                                                                        |
| [ddd4j-extension-license](ddd4j-extension-license/AGENTS.md)     | 许可证签发、安装、验签、有效期和机器约束校验，以及校验结果缓存。                                                           | 扩展调用本仓 `ddd4j-cache`。外部 Javalin 和 Quarkus 适配器将 `LicenseVerify` 接入宿主生命周期。本仓 `ddd4j-auth-license` 有自己的验证器和 Spring 自动配置。[LicenseKit](ddd4j-extension-license/src/main/java/io/ddd4j/extension/license/LicenseKit.java) · [Auth 的独立入口](../ddd4j-auth/ddd4j-auth-license/src/main/java/io/ddd4j/auth/license/DefaultLicenseAutoConfiguration.java) |
| [ddd4j-extension-monitor](ddd4j-extension-monitor/AGENTS.md)     | `Sender` 抽象一条通知，钉钉、飞书、企微实现各自的载荷与 HTTP 客户端。`ApplicationStartReporter` 根据构建信息生成启动通知。 | 应用可用 `Monitor` 创建指定渠道。外部 Boot 绑定属性，Quarkus CDI 可按渠道生产发送器，启动通知是否执行取决于 reporter 的装配。[Monitor](ddd4j-extension-monitor/src/main/java/io/ddd4j/extension/monitor/Monitor.java) · [启动通知](ddd4j-extension-monitor/src/main/java/io/ddd4j/extension/monitor/runtime/ApplicationStartReporter.java)                                               |
| [ddd4j-extension-otel](ddd4j-extension-otel/AGENTS.md)           | 将 HTTP、消息投递等操作映射为 OpenTelemetry span 或指标，并可从 Core 请求上下文提取业务属性。                              | 本仓八个 Web 适配器通过 `WebOtelSupport` 反射接入。`ddd4j-mq-core` 的投递器可接收显式传入的 `OtelMQDeliveryObserver`。两条路径的启用方式不同。[Web 桥接](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/observability/WebOtelSupport.java) · [MQ 观察器](ddd4j-extension-otel/src/main/java/io/ddd4j/extension/otel/OtelMQDeliveryObserver.java)                            |
| [ddd4j-extension-pf4j](ddd4j-extension-pf4j/AGENTS.md)           | 定义插件可实现的扩展点及映射注解，包括认证、参数签名、加解密、Servlet 请求与响应处理。                                     | 宿主将自己的 PF4J `PluginManager` 传给 `PluginUtils` 查找实现，再调用返回的扩展点。本仓七种 runtime 中未发现自动创建管理器或安装这些插件的入口。[插件查找](ddd4j-extension-pf4j/src/main/java/io/ddd4j/extension/pf4j/util/PluginUtils.java)                                                                                                                                             |
| [ddd4j-extension-qlexpress](ddd4j-extension-qlexpress/AGENTS.md) | 封装表达式语法校验、执行选项、类型转换和命名函数，向应用提供 `QLExpressEngine`。                                           | 纯 Java 调用 `QLExpress.create()` 或 builder。外部 Boot、Javalin 和 Quarkus 将引擎装配为容器对象，规则仓储和缓存按宿主需要另行装配。[引擎接口](ddd4j-extension-qlexpress/src/main/java/io/ddd4j/extension/qlexpress/QLExpressEngine.java) · [引擎实现](ddd4j-extension-qlexpress/src/main/java/io/ddd4j/extension/qlexpress/runtime/DefaultQLExpressEngine.java)                         |
| [ddd4j-extension-qrcode](ddd4j-extension-qrcode/AGENTS.md)       | `QrCodeService` 提供二维码编码、解码和批处理，模板注册、变量绑定与资源解析各有接口。                                       | 应用直接使用服务，外部 Boot、Javalin、Quarkus 可将其暴露给 HTTP。默认实现持有批处理线程池，创建服务的一方负责关闭。[默认服务](ddd4j-extension-qrcode/src/main/java/io/ddd4j/extension/qrcode/DefaultQrCodeService.java) · [模板绑定](ddd4j-extension-qrcode/src/main/java/io/ddd4j/extension/qrcode/template/QrCodeTemplateBinder.java)                                                  |

## Core 契约、扩展实现与宿主装配

`ddd4j-core` 提供框架通用语义。例如 `ThreadContext` 提供当前执行线程的业务上下文，OTel 扩展可在创建 span 时读取租户等属性。Excel
读写器可用 Core 的 `BizRuntimeException` 报告处理失败。具体包名标明了契约的所有者。投递观察契约 `MQDeliveryObserver` 属于
`ddd4j-mq-core`，许可证缓存门面 `CacheKit` 属于 `ddd4j-cache`。`Sender`、`QLExpressEngine` 和 `QrCodeService`
分别属于各自扩展，插件发现使用 PF4J 的 `ExtensionPoint`。实现或消费一个扩展接口无需向 Core
增加注册表。[Core 上下文](../ddd4j-core/src/main/java/io/ddd4j/core/context/ThreadContext.java) · [OTel 读取上下文](ddd4j-extension-otel/src/main/java/io/ddd4j/extension/otel/Ddd4jOtel.java) · [投递契约](../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQDeliveryObserver.java)

本仓 `ddd4j-runtime-*` 提供容器与框架绑定。下文中的 Boot、Javalin、Quarkus 扩展装配是 **独立仓库**的源码，分别核对了依赖
DDD4J 2.0.x 的 `ddd4j-boot` 3.3.x、`ddd4j-javalin` 的 `feature/7.1.x` 和 `ddd4j-quarkus` 的 `feature/3.3.x`。例如本仓运行了
Guice runtime，并不会因此执行独立 Javalin 工件里的 `@Provides`。宿主应用还需要选用相应工件、安装模块或满足条件配置。BOM
中出现工件名只能说明版本受管。[运行时职责](../ddd4j-runtime/AGENTS.md) · [依赖版本管理](../ddd4j-dependencies/AGENTS.md)

## 两条可观测性链路，共享 OTel 实现，触发位置不同

```mermaid
flowchart LR
    W[宿主的 HTTP 请求和响应回调] --> B[WebOtelSupport]
    B -->|反射调用| H[WebOtelIntegration / HttpSpan]
    C[Core ThreadContext] -->|提供业务属性| O[Ddd4jOtel]
    H --> O
    M[MQOutboxDispatcher / MQInboxProcessor] -->|投递结果| I[MQDeliveryObserver]
    I -->|显式传入 OTel 实现| T[OtelMQDeliveryObserver]
    T --> N[MqDeliveryMetrics]
    N --> O
    O --> G[宿主配置的 GlobalOpenTelemetry]
```

**HTTP 从原生回调进入。** Guice/Javalin、Quarkus、Micronaut、Vert.x、Helidon、Dropwizard，以及 Spring MVC、WebFlux 两个入口，都在各自的
Web 适配器中调用 `WebOtelSupport`。以 Dropwizard 为例，请求过滤器提取请求头，调用
`startServerSpan → WebOtelIntegration.startServerSpan → HttpSpan.extractContext/serverSpan`，再激活 scope，把 span 和
scope 放进 JAX-RS 请求属性。响应过滤器在 `finally` 中用最终 HTTP 状态结束 span、关闭 scope 并清理属性。OTel
扩展解释传播头和状态，只有宿主过滤器能确定这次请求何时结束。当前 Helidon 请求过滤器同样开启跟踪，但其正常响应过滤器仅处理关联头和
Web 会话，没有相应的 OTel
收尾调用。[Dropwizard 请求](../ddd4j-web/ddd4j-web-dropwizard/src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardRequestFilter.java) · [Dropwizard 响应](../ddd4j-web/ddd4j-web-dropwizard/src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardResponseFilter.java) · [WebOtelIntegration](ddd4j-extension-otel/src/main/java/io/ddd4j/extension/otel/WebOtelIntegration.java) · [Helidon 响应](../ddd4j-web/ddd4j-web-helidon/src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonResponseFilter.java)

桥接类按类名和方法签名加载扩展，缺少实现时调用降级为空操作。`ddd4j-web-webmvc` 将 OTel 工件声明为可选依赖，其余七个 Web
适配器及 `ddd4j-web-core` 对该工件的直接 Maven 依赖为 test scope。部署时由应用提供扩展，并按需配置 OTel
SDK、采样和导出。出现“请求正常但没有 trace”时，先确认进程实际类路径与 SDK 配置，再看该适配器是否在成功和异常路径成对结束
scope/span。[反射入口](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/observability/WebOtelSupport.java) · [MVC POM](../ddd4j-web/ddd4j-web-webmvc/pom.xml) · [Web Core POM](../ddd4j-web/ddd4j-web-core/pom.xml)

**MQ 从投递结果进入。** `MQOutboxDispatcher.dispatch` 领取记录、调用 sender、按存储更新结果与重试策略区分已发布、重试、死信或确认失败，再通知
`MQDeliveryObserver`。Inbox 处理器通过同一接口报告已处理、重复或失败。若组装时传入 `OtelMQDeliveryObserver`，它将这些回调映射到
`MqDeliveryMetrics` 的计数器。默认构造路径使用 `NoopMQDeliveryObserver`。本仓实例化 OTel 实现可见于扩展测试，未发现 runtime
自动注入。修改重试或死信规则应找 MQ 投递器，修改指标名和维度应找 OTel
扩展，启用采集应找创建投递器的宿主。[Outbox 投递器](../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java) · [Inbox 处理器](../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQInboxProcessor.java) · [指标实现](ddd4j-extension-otel/src/main/java/io/ddd4j/extension/otel/MqDeliveryMetrics.java) · [观察器用例](ddd4j-extension-otel/src/test/java/io/ddd4j/extension/otel/OtelMQDeliveryObserverTest.java)

## 许可证验证与插件查找由谁发起

**许可证的签发方、部署方和门禁是三个角色。** `LicenseCreator` 负责签发。部署方可调用
`LicenseKit.from(properties).install()`，内部的 `LicenseVerify.installLicense` 读取许可证，以配置的 JKS 公钥验签，再校验
subject、有效期和机器约束，成功后把 `LicenseInfo` 写入名为 `license` 的缓存。启用校验时，`verifyResult()`
会先检查安装状态。缓存命中仍重新校验约束，缓存未命中才重读文件并验签。关闭校验时返回 `DISABLED`。文件原地替换后，宿主可以显式失效缓存或重新安装。
`uninstall()` 处理当前许可证，`evictCache()` 清理整个 License
缓存域，二者的影响范围不同。[签发](ddd4j-extension-license/src/main/java/io/ddd4j/extension/license/creator/LicenseCreator.java) · [安装与验证](ddd4j-extension-license/src/main/java/io/ddd4j/extension/license/LicenseVerify.java) · [缓存域](ddd4j-extension-license/src/main/java/io/ddd4j/extension/license/LicenseCache.java)

两个实际宿主直接消费较低层的 `LicenseVerify`。Javalin 的 `Ddd4jLicenseJavalinModule` 提供 Guice 单例，按 `installOnStart`
安装，在 JVM 退出时卸载。Quarkus 的 `Ddd4jLicenseQuarkusConfig` 通过 `license.enabled` 控制 CDI 装配，生产实例时安装，
`@PreDestroy` 卸载。许可证是否有效由扩展报告，安装失败时是否拒绝启动、哪些请求应被拒绝由使用结果的宿主决定。排查本仓 Spring
认证模块的许可证门禁时，则从 `io.ddd4j.auth.license`
自己的验证器开始。[Javalin 装配源码](https://github.com/ddd-4-java/ddd4j-javalin/blob/9846c04240a94e9c1d01ac692e5af9d1e12ad711/ddd4j-javalin-auth/ddd4j-javalin-auth-license/src/main/java/io/ddd4j/javalin/auth/license/Ddd4jLicenseJavalinModule.java) · [Quarkus 装配源码](https://github.com/ddd-4-java/ddd4j-quarkus/blob/4beb660c747694fe0c9075055d15859c8b0d77a5/ddd4j-quarkus-auth/ddd4j-quarkus-auth-license/src/main/java/io/ddd4j/quarkus/auth/license/Ddd4jLicenseQuarkusConfig.java) · [本仓 Auth 验证器](../ddd4j-auth/ddd4j-auth-license/src/main/java/io/ddd4j/auth/license/LicenseVerify.java)

**PF4J 查找的是已由宿主管理的插件实例。** `PluginUtils.getRequestExtensionPoint(manager, pluginId, extensionId)` 委托
`getExtensionPoint`，先调用 `manager.getExtensions(type, pluginId)`，再以候选实现类上的 `@ExtensionMapping.id()`
匹配扩展点。按当前实现，参与匹配的候选类需要携带该注解。没有匹配项则返回 `null`。宿主提供已经装载插件的 `PluginManager`
、处理查找结果、调用 Servlet 扩展点并管理插件启停。外部 Boot 的 `ddd4j-boot-extension-pf4j` 提供依赖 POM，对应 Javalin
适配工件也仅从 POM 引入 PF4J
扩展，两者均未提供自动创建管理器或执行请求扩展的生产代码。[查找实现](ddd4j-extension-pf4j/src/main/java/io/ddd4j/extension/pf4j/util/PluginUtils.java) · [映射注解](ddd4j-extension-pf4j/src/main/java/io/ddd4j/extension/pf4j/annotation/ExtensionMapping.java) · [请求扩展点](ddd4j-extension-pf4j/src/main/java/io/ddd4j/extension/pf4j/point/web/ServletRequestExtensionPoint.java)

## 文件、表达式、二维码与通知的宿主交接点

- **Excel 的边界是流、表头和行监听器。** 外部 `ddd4j-boot-extension-excel` 的 `ExcelHttpKit.read` 校验上传文件，从
  `MultipartFile` 取流，再交给 `ExcelKit.importExcel → ExcelImporter → EasyExcel.read(...).sheet().doRead()`
  。默认监听器把有效行和转换错误汇成 `ImportResult`。使用 `BatchReadListener` 时，满批和最后一批交给调用方的 `Consumer`
  ，此模式下导入方法返回空的 `ImportResult`，不能据此判断读到了零行。批数据如何入库、事务多大由消费方决定。下载响应头归 HTTP
  宿主，工作簿字节、样式与模板填充归扩展。[导入器](ddd4j-extension-excel/src/main/java/io/ddd4j/extension/excel/importer/ExcelImporter.java) · [批监听器](ddd4j-extension-excel/src/main/java/io/ddd4j/extension/excel/importer/BatchReadListener.java) · [模板填充](ddd4j-extension-excel/src/main/java/io/ddd4j/extension/excel/fill/ExcelFiller.java) · [Boot 上传入口](https://github.com/ddd-4-java/ddd4j-boot/blob/396791f2dfee5641c0d76154728dce936839a8d0/ddd4j-boot-extensions/ddd4j-boot-extension-excel/src/main/java/io/ddd4j/boot/excel/web/ExcelHttpKit.java)
- **QLExpress 的边界是表达式、变量和函数。** Boot 的 `Ddd4jQLExpressBootAutoConfiguration` 将配置及 `NamedQLFunction` Bean
  交给 builder。Javalin 的 `Ddd4jQLExpressJavalinModule` 提供单例引擎，Quarkus 的 `QLExpressCdiProducer` 用 CDI 组装它。求值最终走
  `DefaultQLExpressEngine.execute → Express4Runner.execute`，语法验证走 `runner.check`。Boot 可另行开启规则仓储、缓存与
  `RuleService`
  。排查规则未加载先找宿主仓储，排查同一表达式和变量为何产生不同结果再看执行选项与已注册函数。[引擎门面](ddd4j-extension-qlexpress/src/main/java/io/ddd4j/extension/qlexpress/QLExpress.java) · [求值与校验](ddd4j-extension-qlexpress/src/main/java/io/ddd4j/extension/qlexpress/runtime/DefaultQLExpressEngine.java) · [Boot 引擎与规则装配](https://github.com/ddd-4-java/ddd4j-boot/blob/396791f2dfee5641c0d76154728dce936839a8d0/ddd4j-boot-extensions/ddd4j-boot-extension-qlexpress/src/main/java/io/ddd4j/boot/qlexpress/Ddd4jQLExpressBootAutoConfiguration.java)
- **二维码的边界是编码请求和输出产物。** `DefaultQrCodeService.generate` 用 ZXing 编码 `command.request` 并回传
  `correlationId` 和 `templateId`。模板查找、变量绑定和资源解析各有独立接口。仅设置 `templateId` 不会触发模板渲染。Boot 的
  `Ddd4jQrCodeBootAutoConfiguration` 生产服务、注册表、绑定器与资源解析器，并用 `destroyMethod="close"` 释放批处理线程池。Servlet
  控制器还需开启 `ddd4j.qrcode.web.enabled`
  。直接构造服务的应用也负责在停机时关闭它。[编码与批处理](ddd4j-extension-qrcode/src/main/java/io/ddd4j/extension/qrcode/DefaultQrCodeService.java) · [资源解析契约](ddd4j-extension-qrcode/src/main/java/io/ddd4j/extension/qrcode/resource/QrCodeResourceResolver.java) · [Boot 服务装配](https://github.com/ddd-4-java/ddd4j-boot/blob/396791f2dfee5641c0d76154728dce936839a8d0/ddd4j-boot-extensions/ddd4j-boot-extension-qrcode/src/main/java/io/ddd4j/boot/qrcode/Ddd4jQrCodeBootAutoConfiguration.java) · [Javalin 路由与关闭入口](https://github.com/ddd-4-java/ddd4j-javalin/blob/9846c04240a94e9c1d01ac692e5af9d1e12ad711/ddd4j-javalin-extensions/ddd4j-javalin-extension-qrcode/src/main/java/io/ddd4j/javalin/qrcode/Ddd4jQrCodeJavalinModule.java)
- **Monitor 的边界是通知内容和渠道回执。** 宿主可用 `Monitor.startupReporter(sender, appName)` 创建 reporter。容器触发
  `@PostConstruct` 或应用显式调用 `init()` 后，它读取 `git.properties` 并将启动通知交给 `Sender`。资源缺失时跳过发送。以飞书为例，
  `FeishuRobotSender` 将正文包装为富文本载荷，`FeishuClient` 发起 HTTP 请求，记录响应或异常，`send` 不向调用方返回送达确认。Boot
  的 `Ddd4jMonitorBootAutoConfiguration` 绑定 `BaseMonitorProperties` 并提供追踪文本辅助对象。Quarkus 的
  `Ddd4jMonitorCdiProducer`
  则按渠道开关构造发送器。仅引入配置模型不足以触发启动通知。[reporter](ddd4j-extension-monitor/src/main/java/io/ddd4j/extension/monitor/runtime/ApplicationStartReporter.java) · [飞书消息封装](ddd4j-extension-monitor/src/main/java/io/ddd4j/extension/monitor/channel/feishu/FeishuRobotSender.java) · [HTTP 客户端](ddd4j-extension-monitor/src/main/java/io/ddd4j/extension/monitor/channel/feishu/FeishuClient.java) · [Boot 属性装配](https://github.com/ddd-4-java/ddd4j-boot/blob/396791f2dfee5641c0d76154728dce936839a8d0/ddd4j-boot-extensions/ddd4j-boot-extension-monitor/src/main/java/io/ddd4j/boot/monitor/Ddd4jMonitorBootAutoConfiguration.java) · [Quarkus 渠道装配](https://github.com/ddd-4-java/ddd4j-quarkus/blob/4beb660c747694fe0c9075055d15859c8b0d77a5/ddd4j-quarkus-extensions/ddd4j-quarkus-extension-monitor/src/main/java/io/ddd4j/quarkus/monitor/Ddd4jMonitorCdiProducer.java)

修改这组模块时，以能够观察到差异的最小边界作为落点。字节内容、表达式求值、证书结果或插件匹配错误，从扩展本身复现。Bean
未创建、路由未暴露、通知没有触发或关闭后资源仍占用，从宿主接线追查。投递结果或请求上下文本身错误，再回到定义该语义的 MQ、Core
或 Web 模块。这样可以保留直接调用、显式注入和框架装配三种现有用法。
