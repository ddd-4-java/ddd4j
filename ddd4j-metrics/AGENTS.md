# ddd4j-metrics 开发指南

观察一个投影流时，可用这组指标查看运行次数、正常返回的事件块所含的事件总数，以及成功轮次的耗时分布。生产代码只有
`OpenTelemetryProjectionMetrics` 一个实现。它从 Core 接收 `ProjectionMetrics` 回调，把数值写入宿主提供的 OpenTelemetry
`Meter`。读取事件、调用视图、推进检查点都发生在 Core
和存储适配器中。SDK、导出器和采集端由宿主配置。[指标实现](src/main/java/io/ddd4j/metrics/OpenTelemetryProjectionMetrics.java) · [模块 POM](pom.xml)

**本仓有投影回调的接入点，没有默认启用的 OTel 投影指标。** 根 POM 聚合 `ddd4j-metrics`，BOM 管理其版本。七种 runtime 的 POM
均未直接引入该工件，仓内直接构造该实现的可执行代码位于模块自身的测试。判断一个应用是否在采集这组指标，要追到实际执行的
`ProjectionRunner`，看传给它的是哪个 `ProjectionMetrics`
实例。[根 POM](../pom.xml) · [BOM](../ddd4j-bom/pom.xml) · [指标实现用例](src/test/java/io/ddd4j/metrics/OpenTelemetryProjectionMetricsTest.java)

## 从 Quarkus durable 定时任务追到一次指标回调

`ddd4j.quarkus.cqrs.projection.mode=durable` 时，`QuarkusJpaViewManager.onStart` 校验事件读取器、持久检查点仓储、JTA 和选中的
runner。由该管理器负责启停时，它把视图、调度器和 runner 交给 `QuarkusProjectionViewManager.assemble` 创建
`DefaultViewManager`。`DefaultViewManager.start` 为每个视图注册调用 `runner.runOnce(view)` 的任务。手动触发则由
`triggerOnce → runAll → runOnce`
到达同一入口。[模式配置](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/config/QuarkusProjectionConfig.java) · [Quarkus 启动](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusJpaViewManager.java) · [视图装配](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionViewManager.java) · [Core 调度回调](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/DefaultViewManager.java)

```mermaid
flowchart TD
    H[DefaultViewManager 注册的定时任务] --> R[QuarkusProjectionRunner.runOnce 进入 JTA]
    R --> C[Core ProjectionRunner 获得流执行权]
    C --> S[发出 started]
    C --> W[读取检查点与事件块，处理视图并更新位置]
    W -->|正常返回| OK[发出 completed 携带事件数、耗时和位移]
    W -->|运行时异常| ERR[发出 failed]
    S --> P[runner 持有的 ProjectionMetrics]
    OK --> P
    ERR --> P
    P -->|未提供实现| N[NoopProjectionMetrics]
    P -->|应用提供 OTel 实现| O[OpenTelemetryProjectionMetrics]
    O --> T[宿主提供的 Meter]
```

装配的关键在 `QuarkusProjectionRunner` 构造器。它从 CDI 的 `Instance<ProjectionMetrics>` 取可解析实例并传给
Core，缺省回退为空实现，候选歧义会报错。应用若提供 `new OpenTelemetryProjectionMetrics(meter)` 作为该 SPI 的 Bean，Core
的回调才会流向这套仪表。普通模式的 `QuarkusCqrsProducer` 使用两参 runner，不能从 durable
模式的接线推断其他模式已开启采集。[durable runner](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionRunner.java) · [普通 runner 工厂](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusCqrsProducer.java)

事务也有自己的结束点。Quarkus 的 `runOnce` 用 `@Transactional` 包住 `super.runOnce(view)`，Core 在方法内部调用
`onRunCompleted`，随后控制权才返回外层事务拦截器。因此指标已记录、外层事务最终提交，是两个不同的观察时刻。要确认持久化结果，应读取相应的检查点和读模型。Panache
的 durable
用例展示了如何在失败和重试后分别检查这两者。[事务入口](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionRunner.java) · [检查点与读模型用例](../ddd4j-data/ddd4j-data-event-store-panache/src/test/java/io/ddd4j/data/event/store/panache/QuarkusDurableProjectionIT.java)

## Core 在什么时刻产生指标

1. **进入一轮运行。** `ProjectionRunner.runOnce` 先校验视图名、`streamId` 和批大小，再取得同一 runner
   内该流的执行权。校验失败、同流并发重入被拒绝，都发生在 `onRunStarted` 之前。取得执行权后才记起始时间、通知
   started、读取旧检查点和事件块。`ProjectionView.getStreamId()`
   默认返回视图名，实现可以覆盖。[运行器](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java) · [视图契约](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionView.java)
2. **处理事件和位置。** 未配置 `ProjectionCommitter` 时，有事件才调用 `view.handleEvents`，下一位置大于旧位置才调用
   `updateProjectionPosition`。传入 committer 时，由它按预期旧位置执行视图工作与检查点的条件提交。`COMMITTED` 且位置向前才产生正位移，
   `SUPERSEDED` 表示旧位置已被其他执行者推进，`FAILED`
   或空结果会触发失败。[条件提交契约](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionCommitter.java) · [提交结果](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionCommitResult.java)
3. **发出终态回调。** 正常路径传给 `onRunCompleted` 的是源块 `events.size()`、本轮经过的纳秒数和位置增量。计时覆盖读取、视图处理及
   runner 内的检查点操作。运行区间抛出 `RuntimeException` 时，Core 调用 `onRunFailed` 后重新抛出，并在 `finally` 释放流执行权。
   `Error` 不进入失败回调。自定义指标实现若在 completed 中抛出运行时异常，也会进入
   failed，所以失败计数本身无法说明哪一步失败。[Core 回调位置](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java)

两个例子决定了如何读报表。 **空块也可能推进检查点**，此时事件增量为 0，仍有一条成功耗时。 **过期批次也可能增加事件计数**，当
committer 对含 10 个事件的块返回 `SUPERSEDED`，按契约跳过视图工作，Core 仍会给 completed 传入 `eventCount=10`、
`positionAdvance=0`。因此 `event.count` 统计的是正常返回批次里的事件数，不能用于推算实际写入行数、检查点或积压量。

同在 Core 的 `ProjectionDispatcher` 也值得区分。它的批处理入口使用内部创建的两参 runner，默认采用 Noop。`dispatchOne`
的单事件分派有独立的位置更新路径。仅看到某个 `ProjectionHandler` 执行，无法推断上面的三个指标回调已送达
OTel。[分派器](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/handler/ProjectionDispatcher.java)

## 这个实现写出的四个指标

指标名和属性键由 Core 的 `ProjectionConstants` 定义。本实现为四个仪表都只添加 `streamId` 这一项指标属性。构造器可以直接接收
`Meter`，也可接收 `OpenTelemetry` 和 `instrumentationScope` 来取得指定的 Meter。scope 由宿主选择，`streamId`
来自当次回调。[名称与属性常量](../ddd4j-core/src/main/java/io/ddd4j/core/constant/ProjectionConstants.java) · [OTel 记录实现](src/main/java/io/ddd4j/metrics/OpenTelemetryProjectionMetrics.java)

| 指标                            | 仪表                         | 什么时候写，写什么                                                              |
|---------------------------------|------------------------------|---------------------------------------------------------------------------------|
| `ddd4j.projection.run.count`    | `LongCounter`                | `onRunStarted` 加 1。包括其后执行失败的轮次。                                   |
| `ddd4j.projection.event.count`  | `LongCounter`                | `onRunCompleted` 加 `eventCount`。失败回调不补记事件。                          |
| `ddd4j.projection.run.duration` | `DoubleHistogram`，单位 `ms` | `onRunCompleted` 记录 `durationNanos / 1_000_000.0`。失败轮次没有这条耗时样本。 |
| `ddd4j.projection.run.error`    | `LongCounter`                | `onRunFailed` 加 1。异常类型、消息和堆栈不会成为该指标的属性。                  |

`positionAdvance` 虽然由 Core 传入，适配器没有为它创建仪表。`onCircuitOpened` 和 `getLastRunInfo` 也沿用 SPI 的默认实现。Core
的 `runAllIsolated` 按视图名累计连续失败，在 5 的倍数次发出熔断通知，随后继续处理其他视图。本模块不把这个通知转为指标。
`getProjectionStatus(streamId)`
仍能读取仓储位置和本地运行状态，仅装此适配器时，最近运行时间、上次事件数和错误信息会使用状态对象的缺省值。[指标 SPI](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionMetrics.java) · [运行状态与隔离执行](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java)

## 七种 runtime 的接入现状

| 宿主            | 当前生产源码的接线                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
|-----------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Quarkus         | durable runner 解析 CDI 的 `ProjectionMetrics`，见上方调用链。另一条 producer 路径创建两参 runner。[durable 接线](../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionRunner.java)                                                                                                                                                                                                                                                 |
| Spring          | `SpringProjectionConfig` 将宿主提供的 `ProjectionRunner` 注入视图管理器。在宿主构造 runner 时传入指标实现即可使用三参或四参构造器。单独提供一个 Meter 不会改写已有 runner。[Spring 配置](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/config/SpringProjectionConfig.java)                                                                                                                                                                                 |
| Guice / Javalin | `GuiceDddModule` 和 `GuiceProjectionModule` 内置工厂都创建两参 runner，走 Core 的 Noop。[DDD 装配](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceDddModule.java) · [投影模块](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceProjectionModule.java) |
| Micronaut       | `MicronautProjectionFactory` 把位置服务和 reader 传给两参 runner。[工厂](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionFactory.java)                                                                                                                                                                                                    |
| Vert.x          | `VertxProjectionFactory` 的装配使用位置仓储构造 `DefaultProjectionService`，再提供 reader，内建 runner 使用 Noop。[工厂](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionFactory.java)                                                                                                                                                                |
| Helidon         | `Ddd4jHelidonExtension` 为视图管理器组装两参 runner。[CDI 扩展](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)                                                                                                                                                                                                                       |
| Dropwizard      | `DropwizardProjectionFactory.create` 将两参 runner 交给管理器。[工厂](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/projection/DropwizardProjectionFactory.java)                                                                                                                                                                                                    |

Spring、Quarkus、Guice 还各有一个实现相同 SPI 的 `MicrometerProjectionMetrics`。它们使用 `MeterRegistry`，以 `stream` 为标签记录
`projection.events.total`、`projection.run.duration`、`projection.errors.total`，并按流保存最近运行信息，供状态查询使用。这套名称、标签和状态能力与上表四个
OTel 仪表均有区别。在管理器中看到 `getLastRunInfo` 的读取，只能说明它能展示该信息，采集仍取决于执行任务的 runner
收到了哪个实现。[Spring 实现](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/projection/MicrometerProjectionMetrics.java) · [Quarkus 实现](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/MicrometerProjectionMetrics.java) · [Guice 实现](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/projection/MicrometerProjectionMetrics.java)

宿主自行组装时，已有 `projectionService`、`reader`、`committer` 和应用配置的 `meter` 即可把同一个指标对象接到实际调度的
runner。已有持久化路径应保留其 committer 或框架事务边界。测试依赖 `opentelemetry-sdk-testing` 只在 test
scope。要从进程之外看到数据，宿主还需配置能实际采集、导出的
SDK。[构造器及 Noop 回退](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java) · [依赖范围](pom.xml)

```java
ProjectionMetrics metrics = new OpenTelemetryProjectionMetrics(meter);
var runner = new ProjectionRunner<>(projectionService, reader, metrics, committer);
```

相邻适配仓也按“是否把实现传给 runner”区分。在依赖 DDD4J 2.0.x 的 `ddd4j-boot` 3.3.x、`ddd4j-javalin` 的 `feature/7.1.x` 和
`ddd4j-quarkus` 的 `feature/3.3.x` 版本快照中，未找到为应用创建 `OpenTelemetryProjectionMetrics` 的生产代码。Boot 配置了
SDK 或 OTLP 导出器，只能说明具备导出条件。

## 和 OTel 扩展怎样分工

| 想观察什么                                       | 入口与结果                                                                                                                                                                                                                                                                                                                                                                        |
|--------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 一个流累计跑了几轮、每轮花多久                   | `ddd4j-metrics` 接受 Core 生命周期回调，通过注入的 Meter 写计数器和直方图。                                                                                                                                                                                                                                                                                                       |
| 某段投影代码在一次调用链里耗时多久、抛了什么异常 | `ddd4j-extension-otel` 的 `EventSpan.projection(name, supplier)` 显式包裹业务调用，通过 `Ddd4jOtel` 获取 tracer，开启名为 `ddd4j.projection.run` 的内部 span，记录异常并在 `finally` 结束。开启 span 不会触发 `ProjectionMetrics` 回调，配置本模块也不会自动生成 span。[EventSpan](../ddd4j-extensions/ddd4j-extension-otel/src/main/java/io/ddd4j/extension/otel/EventSpan.java) |
| 消息是否投递、重试或重复消费                     | `OtelMQDeliveryObserver` 接收 `ddd4j-mq-core` 的投递回调，由 `MqDeliveryMetrics` 记录 Inbox/Outbox 指标。投递成功与某个投影处理完成是两个独立的事实。[投递观察器](../ddd4j-extensions/ddd4j-extension-otel/src/main/java/io/ddd4j/extension/otel/OtelMQDeliveryObserver.java) · [扩展接入说明](../ddd4j-extensions/AGENTS.md)                                                     |

维护时，改变“什么算作一轮完成”应改 Core 的运行器和回调契约。改变仪表名、属性或单位，应检查本模块及使用这些字段的监控查询。排查“投影在跑但没有指标”时，先确认运行器实例与实现的绑定，再看
Meter 的 scope 和宿主导出配置。仓内 `OpenTelemetryProjectionMetricsTest` 通过 `SdkMeterProvider` 和
`InMemoryMetricReader` 直接验证回调到仪表，例如输入 10 个事件和 5,000,000 纳秒，对应事件增量 10、耗时 5 毫秒。Core
的失败与检查点语义由单独的 runner
用例覆盖。[指标数值用例](src/test/java/io/ddd4j/metrics/OpenTelemetryProjectionMetricsTest.java) · [Core 失败契约用例](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-core/src/test/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunnerFailureContractTest.java)
