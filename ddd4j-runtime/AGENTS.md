# ddd4j-runtime

本指南适用于 [ddd4j-runtime](pom.xml) 下七个生产运行时和共享测试模块。修改前先读[仓库指南](../AGENTS.md)
和对应模块的指引。按[三线兼容与依赖维护](../AGENTS.md#dependency-guide)核对目标发行线的 JDK、Spring 和宿主 API。

**新增实现、调整包结构和审查目录时，必须遵守[第九节「运行时目录标准」](#runtime-layout-standard)。**
第二至七节记录当前实现，第八节区分待治理项与必须保留的框架差异。变更既有入口时同步修改所有实际引用和原生注册点。

## 一、整体架构与运行时边界

DDD4J 将领域模型、命令路由、事件和投影算法放在框架中立的内核。运行时负责把这些能力接入所选容器，管理发现、注册、事务入口、启动、停止和调度。应用或外部脚手架选择
Web、存储、消息与认证适配器。下图描述装配关系，各节点之间的连线不代表所有模块都要声明直接 Maven 依赖。

```mermaid
flowchart TB
    App["业务应用、脚手架与 ddd4j-samples"]
    Web["ddd4j-web · HTTP 接入"]
    subgraph R["ddd4j-runtime · 选择一种容器接入"]
        direction LR
        Spring["Spring"]
        Quarkus["Quarkus"]
        Guice["Guice / Javalin"]
        Micronaut["Micronaut"]
        Vertx["Vert.x"]
        Helidon["Helidon"]
        Dropwizard["Dropwizard"]
    end
    Core["ddd4j-core · 领域契约、命令总线、事件与投影 SPI"]
    Data["ddd4j-data · 持久化与事件存储"]
    MQ["ddd4j-mq · 消息交付"]
    Auth["ddd4j-auth · 认证与授权"]
    Kit["ddd4j-kit · 通用工具"]
    App --> Web
    App --> R
    App --> Data
    App --> MQ
    App --> Auth
    Web --> Core
    R --> Core
    Data --> Core
    MQ --> Core
    Auth --> Core
    Core --> Kit
```

Spring MVC 和 WebFlux 共用 Spring Runtime，Javalin 使用 Guice 接线。聚合 POM 的八个子模块中，七个提供生产适配，
`ddd4j-runtime-testkit` 提供共享契约与夹具。不要按 Web 接入数量推导生产运行时数量。

### 按变更选择模块

| 工件                                                           | 修改范围                                       |
|----------------------------------------------------------------|------------------------------------------------|
| [ddd4j-runtime-testkit](ddd4j-runtime-testkit/AGENTS.md)       | 跨容器的服务注册、就绪状态和 CQRS 测试契约     |
| [ddd4j-runtime-spring](ddd4j-runtime-spring/AGENTS.md)         | Spring Bean 发现、命令事务与投影调度           |
| [ddd4j-runtime-quarkus](ddd4j-runtime-quarkus/AGENTS.md)       | Quarkus CDI 命令路由与上下文生命周期           |
| [ddd4j-runtime-guice](ddd4j-runtime-guice/AGENTS.md)           | Guice 绑定、可选能力与 Javalin 运行时接线      |
| [ddd4j-runtime-micronaut](ddd4j-runtime-micronaut/AGENTS.md)   | Micronaut Bean 工厂、投影调度及启停            |
| [ddd4j-runtime-vertx](ddd4j-runtime-vertx/AGENTS.md)           | Vert.x EventBus 的本地分发、命令和投影生命周期 |
| [ddd4j-runtime-helidon](ddd4j-runtime-helidon/AGENTS.md)       | Helidon MP 的 CDI 扩展、配置与显式投影         |
| [ddd4j-runtime-dropwizard](ddd4j-runtime-dropwizard/AGENTS.md) | Dropwizard Bundle 的资源注册、就绪检查与关闭   |

### 七种容器共同交付什么

把同一笔订单命令交给不同容器时，业务仍依赖 Core 的命令接口。Spring
在 [SpringCommandBus.afterSingletonsInstantiated](ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/command/SpringCommandBus.java)
收集执行器，Guice
在 [GuiceCommandModule.commandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCommandModule.java)
枚举绑定。Dropwizard 则从 Bundle 的执行器集合组装总线。适配器决定“容器里有哪些执行器、何时可用”，业务命令与执行结果的含义由核心契约和业务实现决定。

投影让这个边界更明显。[VertxProjectionFactory.borrowed](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionFactory.java)
接受宿主提供的调度器，[Ddd4jHelidonExtension.start](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)
从 CDI 解析显式启用的视图管理器。视图、事件来源与检查点要在装配处会合，调度器和容器引用还须有明确的关闭者。第九节据此划分目录，定位职责时先追入口与资源所有者。

## 二、七种运行时的目录现状与演进

统计范围为各实现的 `src/main/java/io/ddd4j/{framework}/`，仅计算一级子目录。根包中的 Java
文件、二级目录、资源、测试和构建产物不计入。表中「有」表示有独立目录，「—」表示该目录不存在。判断能力是否可用，还要看实际装配入口、外部
SPI 和启用条件。

| 一级目录         | Spring | Quarkus | Guice  | Micronaut | Vert.x | Helidon | Dropwizard |
|------------------|:------:|:-------:|:------:|:---------:|:------:|:-------:|:----------:|
| `annotation`     |   有   |   有    |   有   |     —     |   —    |    —    |     —      |
| `aspect`         |   有   |    —    |   有   |     —     |   —    |    —    |     —      |
| `command`        |   有   |   有    |   有   |    有     |   有   |   有    |     有     |
| `config`         |   有   |   有    |   —    |     —     |   —    |    —    |     —      |
| `context`        |   有   |   有    |   有   |     —     |   —    |    —    |     —      |
| `delivery`       |   有   |    —    |   —    |     —     |   —    |    —    |     —      |
| `event`          |   有   |   有    |   有   |    有     |   有   |   有    |     有     |
| `extension`      |   —    |    —    |   —    |     —     |   —    |   有    |     —      |
| `health`         |   —    |   有    |   —    |    有     |   —    |   有    |     有     |
| `i18n`           |   有   |   有    |   有   |    有     |   有   |   有    |     有     |
| `module`         |   —    |    —    |   有   |     —     |   —    |    —    |     —      |
| `projection`     |   有   |   有    |   有   |    有     |   有   |   有    |     有     |
| `properties`     |   有   |    —    |   —    |     —     |   —    |    —    |     —      |
| `repository`     |   有   |   有    |   有   |     —     |   —    |    —    |     —      |
| `scheduler`      |   有   |   有    |   有   |    有     |   有   |   有    |     有     |
| `subject`        |   有   |   有    |   有   |    有     |   有   |   有    |     有     |
| `util`           |   有   |    —    |   —    |     —     |   —    |    —    |     —      |
| **一级目录合计** | **14** | **12**  | **12** |   **7**   | **6**  |  **8**  |   **7**    |

Spring、Quarkus、Guice 保留了组合注解、上下文和检查点适配等扩展。Micronaut、Vert.x、Helidon、Dropwizard 直接接收存储
SPI，目录更精简。旧的 `ddd4j-data-cqrs-*` 和 `ddd4j-data-projection-*` 中的容器装配已归入对应
Runtime，迁移背景、旧坐标和消费者引用见[迁移说明](../REFACTOR_MIGRATION.md)。

| 历史提交    | 涉及的组织调整                        |
|-------------|---------------------------------------|
| `640248f63` | 首先按职责整理 Guice、Spring、Quarkus |
| `68976e191` | 统一七种运行时的职责目录和回归入口    |
| `b5048918a` | 统一国际化与主体装配目录              |
| `851d2b6ef` | 统一运行时提供者并收敛语言解析        |
| `8e898e134` | 规范部分实现类的前缀和 Javadoc        |

目录数量是当前结构的记录，不能用作验收指标。新增或迁移目录时同步维护本表、对应模块指南与第九节的适用说明。

## 三、六项共同职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                                   |
|--------------|------------------------------------------------------|--------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus`                |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`、`LocalEventMessageCodec` |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                                   |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner`                |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器                      |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                                |

七个生产运行时分别提供 `i18n/<框架>I18nProvider` 和 `subject/<框架>SubjectProvider`。维护时保留以下行为。

- 标准资源包 `i18n/messages` 按请求语言查找，参数使用 printf 格式，缺少翻译时返回原键。Spring 和 Micronaut 还支持各自容器的消息源。
- 主体优先取当前请求的认证身份，再从容器或启动入口配置的后端取得。Micronaut、Helidon、Vert.x 和 Dropwizard
  的默认入口保留内存认证能力，应用配置的认证提供器优先。
- 基础接入与显式投影接入分开。具备投影目录不代表启动时一定创建调度任务。按各自入口核实启用条件、事件来源、检查点、业务视图及资源所有权。
- 公共注册、就绪状态及 CQRS 行为由 [runtime-testkit](ddd4j-runtime-testkit/AGENTS.md)
  提供共享断言。容器实际发现、线程切换、事务代理、启动失败回滚和销毁顺序在目标框架验证。

## 四、各运行时的装配方式与特有目录

以下路径均相对于各模块的框架根包。定位类时先看生产入口，再沿注册点查看消费者。仅有类文件、注解或依赖声明，无法证明该能力已随容器启动。

### 4.1 Spring

通过 `@Configuration`、`@Bean`、`@Import` 和 AOP 分开装配各项能力。根包没有单一的 `Ddd4jSpringRuntime` 入口。

- [SpringCoreConfig](ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/config/SpringCoreConfig.java)
  装配基础服务和就绪状态注册表。[SpringCommandConfig](ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/config/SpringCommandConfig.java)
  启用命令发现。保留 `@Import(SpringCommandConfig.class)` 和显式传入 `ApplicationContext`、`CommandRegistry` 的接入方式。
- [SpringProjectionConfig](ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/config/SpringProjectionConfig.java) 适配
  `TaskScheduler`，将调度器、`ProjectionRunner` 和业务视图交给 `SpringProjectionViewManager`。
- `annotation`、`aspect`、`config`、`context`、`properties` 承担组合注解、切面、配置、上下文和属性绑定。`repository/jpa` 与
  `repository/legacy` 保留各自的实体与扫描边界。
- `delivery` 有 MQ、集成事件写入、Inbox 和 Outbox 装配。`util` 保留 `BeanKit`、`ClassKit`、`I18nKit`、`SignKit`
  。这些历史职责按第八节评估，其他运行时不照搬。

### 4.2 Quarkus

[DddInitializer](ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/DddInitializer.java) 观察 `StartupEvent` 和
`ShutdownEvent`，与 `Ddd4jQuarkusRuntime` 配合管理容器生命周期。CDI 负责 Bean 发现和注入，需保留业务替代 Bean、默认 Bean
唯一性及请求上下文恢复行为。

- ArC 通过 `annotation/ddd` 中的 CDI stereotype 发现服务。实体和值对象保持普通领域类型。`context` 管理上下文。
- [QuarkusCqrsProducer](ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusCqrsProducer.java)
  参与投影服务与位置仓储装配。保留 `ddd4j.quarkus.cqrs.projection.mode`，`durable` 使用持久投影，`legacy` 沿用原有 cron
  和业务回调。
- `scheduler` 中的 `QuarkusNumericProjectionScheduler`、`QuarkusViewScheduler`、`QuartzViewScheduleHandle`、
  `RunnableHolder`、`RunnableJob` 分担数值周期、Quartz 任务与取消句柄的适配。不能仅按类名相似合并两条调度路径。

### 4.3 Guice 与 Javalin

[GuiceDddModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceDddModule.java)
负责绑定。Guice 提供依赖注入，Javalin 提供 HTTP 接入，两者共用此运行时。

- `GuiceDddModule.basic()` 安装核心 SPI 和命令能力，不安装投影、存储或
  ORM。显式投影可组合 [GuiceProjectionModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceProjectionModule.java)
  ，并绑定事件读取器和位置仓储。
- 完整模块的 `configure()` 默认绑定内存仓储，`ViewManager` 和 `ViewScheduler` 同时绑定到 `GuiceViewManager` 单例。因而当前
  `scheduler` 下只有 Javalin 专属调度实现。拆分时要保留单例、线程池、调度取消和关闭语义。
- Javalin 的命令、投影和调度入口分别位于 `command/javalin/JavalinCommandBus`、
  `projection/javalin/JavalinProjectionViewManager`、`scheduler/javalin/JavalinProjectionScheduler`。保留显式工厂及专属子包。
- 基础、命令、投影、JDBC、扫描绑定及可选能力 Module 的实现都在 `module`。应用从该包直接引用对应的 Module。变更绑定或 provider
  签名时核实基础 Injector 的可选依赖隔离。

### 4.4 Micronaut

[Ddd4jMicronautFactory](ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/Ddd4jMicronautFactory.java)
负责运行时启动、就绪注册表和关闭回调。`command/MicronautCommandFactory` 与 `event/MicronautEventFactory` 通过
`@Requires(missingBeans = …)` 提供缺省命令注册表、总线与事件发布器。国际化、主体和投影工厂也保留在各自的职责包。

[MicronautProjectionFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionFactory.java)
受 `ddd4j.cqrs.projection.enabled=true`
控制。启用时由应用提供唯一的真实事件读取器和持久位置仓储，按条件装配服务、运行器、调度器和管理器。未启用时基础上下文仍可建立。注意首次提交、后续任务交错及部分启动失败时的资源释放和
SPI 恢复。

### 4.5 Vert.x

[Ddd4jVertxRuntime](ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java) 通过 `create(...)` 和
`createWithProjection(...)` 显式接线。调用方传入 Vert.x、执行器以及可选投影所需的仓储、读取器和视图。没有独立 `config` 或
`health` 包，运行时通过 `readiness()` 暴露就绪状态。

`event` 通过 EventBus 做本地分发，包含 `LocalEventMessageCodec`。本地交付不要求网络编解码。投影由 timer 触发、worker 执行，失败交给
Vert.x 异常处理器。关闭调度器取消后续触发，传入的 Vert.x 实例仍由调用方关闭。

### 4.6 Helidon

Helidon MP 的 CDI 扩展负责注册 Bean、启动运行时和关闭时释放引用。扩展实现位于 `extension`，服务描述符记录其完整类名。根包保留
`Ddd4jHelidonConfig` 和 `Ddd4jHelidonRuntime`
。参见 [扩展实现](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)
和 [SPI 声明](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/resources/META-INF/services/jakarta.enterprise.inject.spi.Extension)。

MP 使用 `ddd4j.cqrs.projection.enabled=true` 显式启用投影并提供事件来源、持久位置和视图。SE
保留公开工厂和应用手动接线。扩展启动失败时释放已取得的引用，关闭多个资源时保留首个失败并继续释放余项。移动扩展类时必须同步
SPI 文件中的完整类名。

### 4.7 Dropwizard

[Ddd4jBundle](ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java) 通过 `withProjection(...)`
接收位置仓储、事件读取器和视图，在 `Environment` 中注册 `ddd4j-readiness`，将组装好的 `Ddd4jDropwizardRuntime` 交给
`lifecycle().manage(...)` 托管。保留 Bundle、健康检查和 Managed 的注册与关闭顺序。

`Ddd4jLogbackAccessRequestLayout` 和 `Ddd4jLogbackAccessRequestLogFactory`
当前位于根包。它们属于访问日志适配，后续按第八节评估归属，不能随包整理改变已有日志配置和类名引用。

## 五、检查点仓储与投影装配

七种运行时启用持久投影时都需要持久化的 `ProjectionPositionRepository`。应用可以使用框架专属适配，也可以接入已有数据组件或自行提供实现。还须检查
`EventChunkReader`、视图和事务装配。运行时的 `repository` 目录只存放该框架确实拥有的仓储适配。

| 运行时     | 自带仓储适配 | 位置来源与接入方式                                                                                            |
|------------|--------------|---------------------------------------------------------------------------------------------------------------|
| Spring     | 有           | `repository/jpa` 和 `repository/legacy` 分别对接各自的实体及 Spring Data 仓储。显式投影入口接收已装配的运行器 |
| Quarkus    | 有           | `repository/jpa` 提供 JPA 适配，结合 CDI 选择和投影模式确认实际位置来源                                       |
| Guice      | 有           | 提供 JDBC 与内存适配，按基础模块、完整模块或显式投影模块的绑定选择                                            |
| Micronaut  | 无           | 从 Bean 上下文取得应用提供的位置仓储                                                                          |
| Vert.x     | 无           | 通过 `createWithProjection(...)` 显式传入                                                                     |
| Helidon    | 无           | MP 通过 CDI 获取，SE 由应用显式接线                                                                           |
| Dropwizard | 无           | 通过 `Ddd4jBundle.withProjection(...)` 传入                                                                   |

下图以通过 `DefaultProjectionService` 组装运行器的路径说明契约关系。各容器可以直接接收装配完成的服务或运行器。

```mermaid
flowchart TB
    Builtin["Spring、Quarkus、Guice 的仓储适配"] --> Position["ProjectionPositionRepository"]
    External["应用提供的仓储实现"] --> Position
    Position --> Service["DefaultProjectionService"]
    Service --> Runner["ProjectionRunner"]
    Reader["EventChunkReader"] --> Runner
    Scheduler["框架调度器"] --> Manager["投影视图管理器"]
    Manager --> Runner
    Runner --> View["业务视图处理事件"]
    View -->|处理成功| Save["按投影契约保存检查点"]
    View -->|处理失败| Fail["传播失败，不能把失败批次标记为完成"]
```

- Micronaut、Vert.x、Helidon、Dropwizard 继续接收存储 SPI，禁止为对齐目录补建仓储。Vert.x 和 Dropwizard
  上述持久投影入口会拒绝内置内存位置仓储或空事件读取器。
- 保留 Spring
  两套实体的独立扫描。第一次读到默认位置值对象时，持久化适配器需转换为自身实体，不能直接强转。涉及历史仓储时先核对[旧实体转换实现](ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/repository/legacy/SpringJpaProjectionPositionRepository.java)。
- 核实检查点与视图写入的事务边界、失败后的恢复行为和跨实例协调。运行器对单实例同一 `streamId` 的互斥不能替代这些保证。将存储实现下沉到
  `ddd4j-data` 前须核实实体扫描、事务参与、SPI 行为和现有消费者。

## 六、就绪状态与原生健康检查

七种运行时都使用 `RuntimeReadinessRegistry`。注册表管理就绪状态，`health` 中的适配器负责将其接入框架原生检查机制。两者分别核实。

| 运行时     | 注册表装配或持有位置            | Runtime 内的独立原生适配            |
|------------|---------------------------------|-------------------------------------|
| Spring     | `SpringCoreConfig`              | 无                                  |
| Quarkus    | `Ddd4jQuarkusRuntime`           | `QuarkusReadinessHealthCheck`       |
| Guice      | `Ddd4jGuiceRuntime`             | 无                                  |
| Micronaut  | `Ddd4jMicronautRuntime`         | `MicronautReadinessHealthIndicator` |
| Vert.x     | `Ddd4jVertxRuntime.readiness()` | 无                                  |
| Helidon    | `Ddd4jHelidonRuntime`           | `HelidonReadinessHealthCheck`       |
| Dropwizard | `Ddd4jDropwizardRuntime`        | `DropwizardReadinessHealthCheck`    |

有注册表不能推导出应用已暴露健康端点。补充原生接入前先核实框架、Web
适配或外部脚手架是否已有注册，避免相同检查被重复注册。需要新增适配时复用现有注册表，并验证贡献者状态能传到框架检查结果。

## 七、命令总线与容器语义

公共命令路由由 [DefaultCommandBus](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
实现。各运行时允许通过组合委托或继承复用，优先保留执行器发现时机、容器代理、上下文和事务契约。

| 运行时或接入方式        | 总线类型                                                                                                 | 复用方式与接入特点                                                                                      |
|-------------------------|----------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| Spring                  | [SpringCommandBus](ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/command/SpringCommandBus.java)     | 实现 `CommandBus` 和 `SmartInitializingSingleton`，单例初始化完成后发现执行器，委托内核并由事务代理包装 |
| Quarkus                 | [QuarkusCommandBus](ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/command/QuarkusCommandBus.java) | 实现 `CommandBus`，组合内核，适配 CDI、替代 Bean 和缺失路由发现                                         |
| Guice                   | `GuiceCommandBus`                                                                                        | 继承 `DefaultCommandBus`，通过 `GuiceCommandModule` 绑定                                                |
| Javalin（Guice 模块内） | `JavalinCommandBus`                                                                                      | 继承 `DefaultCommandBus`，保留 `create(...)` 工厂                                                       |
| Micronaut               | `MicronautCommandBus`                                                                                    | 继承 `DefaultCommandBus`，从 BeanContext 取得执行器                                                     |
| Vert.x                  | `VertxCommandBus`                                                                                        | 继承 `DefaultCommandBus`，由显式入口提供执行器                                                          |
| Helidon                 | `HelidonCommandBus`                                                                                      | 继承 `DefaultCommandBus`，支持显式装配和 ServiceLoader 发现。MP 的 CDI 扩展还可直接装配内核默认总线     |
| Dropwizard              | `DropwizardCommandBus`                                                                                   | 继承 `DefaultCommandBus`，由应用或 Bundle 提供执行器                                                    |

1. 按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。缺失路由钩子发现成功后复用已缓存的执行器。
2. Spring 命令经真实事务代理调用时，正常返回提交，包括返回业务失败的 `R`。抛出运行时异常按默认规则回滚。变更包名、发现方式或调用路径时不得改变事务传播、执行线程和异常语义。
3. Quarkus 保留启动时重复注册检查、延迟发现、业务替代 Bean 和请求上下文恢复。其他容器的事务保证以具体入口为准，不能照搬
   Spring 的代理语义。

## 八、应统一的组织方式与需要保留的差异

### 8.1 目录归属与迁移目标

下表用于确定新代码位置及后续专项迁移方向。既有公开路径在完成兼容性评估和消费者迁移前继续保留。

| 当前差异                                                    | 目标归属                                               | 迁移注意事项                                                                                                                    |
|-------------------------------------------------------------|--------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------|
| Spring 为 `annotation`，Guice、Quarkus 为 `annotation/ddd`  | 统一到 `annotation`                                    | `ApplicationService` 等组合注解分别保留 Spring `@Service`、Guice `@Singleton`、CDI `@Stereotype` 和 `@ApplicationScoped` 等语义 |
| Spring、Quarkus、Guice 有 `config`，Helidon 配置类在根包    | 框架级配置归 `config`                                  | 保留配置键和默认行为，单一职责工厂跟随所属能力                                                                                  |
| Helidon 的 CDI 扩展实现在 `extension`，SPI 指向扩展完整类名 | 容器扩展归 `extension`                                 | 检查 SPI 资源、发现机制和实际启动                                                                                               |
| Guice 的注入模块均位于 `module`                             | 专用依赖注入模块归 `module`                            | 保留公开入口与可选依赖隔离，避免基础接入强制加载 ORM 等组件                                                                     |
| Dropwizard 两个访问日志类在根包                             | 优先核对日志扩展模块，确属运行时的日志适配归 `logging` | 检查工厂注册、外部类名引用和日志配置                                                                                            |
| 根包辅助类、类名前缀不一致                                  | 根包优先保留公开启动入口，内部类按职责命名             | 沿用公开 Config、Module、Factory、Extension、Bundle、Runtime 接入方式，不为统一前缀批量改名                                     |

### 8.2 需要专项评估的职责边界

| 当前实现                                     | 先核实的内容与处理原则                                                                                     |
|----------------------------------------------|------------------------------------------------------------------------------------------------------------|
| Spring `util`                                | 逐个与 `ddd4j-kit` 比对，通用行为一致时复用，保留真正依赖 Spring 的容器、消息源和类型解析语义              |
| Spring `delivery`                            | 对照 `ddd4j-mq` 的集成事件、Inbox、Outbox 及 Spring 桥接，区分 Bean 装配和消息交付算法，保留事务与幂等边界 |
| Spring `repository/legacy`                   | 明确历史调用方、实体扫描、表映射和退役条件。旧包名不能单独作为删除理由                                     |
| Guice `GuiceViewManager`                     | 评估管理与调度拆分，核对双接口绑定、任务取消、并发行为及资源释放                                           |
| Guice JDBC、Spring JPA、Quarkus JPA          | 与 `ddd4j-data` 的位置存储实现对照，复用前确认仓储契约、位置转换、事务和恢复行为                           |
| Guice Cache、Crypto、Logs、MyBatis 等 Module | 将可选绑定与具体能力实现区分开，不能让基础接入依赖全部扩展                                                 |
| 原生健康检查                                 | 先核实实际暴露需求和已有集成，再补充缺失适配，不能创建无业务作用的检查类                                   |

### 8.3 必须保留的框架差异

Spring 的声明式配置与代理、Quarkus 的 CDI Producer 和 Quartz、Guice 的 Module、Micronaut 的 Factory、Vert.x 的 EventBus 与
Codec、Helidon MP 的 CDI Extension 和 SE 的手动装配、Dropwizard 的 Bundle 与 Managed 都有具体作用。目录统一不得改变这些机制，也不得取消
Guice 下 Javalin 专属的三个子包。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

**本节是七种生产运行时的包布局和职责归属标准。** 新增类、新增子包、目录迁移和代码审查必须遵守。对既有代码进行局部修复时保留历史入口和行为，只有在明确的迁移范围内才调整公开路径。共享测试模块
`ddd4j-runtime-testkit` 使用 `io.ddd4j.runtime.testkit`，不套用生产目录模板。

### 9.1 标准目录树

生产路径为 `ddd4j-runtime-{framework}/src/main/java/io/ddd4j/{framework}/`。框架名取 `spring`、`quarkus`、`guice`、
`micronaut`、`vertx`、`helidon`、`dropwizard`。Java 包名为 `io.ddd4j.{framework}`，测试源码在 `src/test/java` 下按声明包名放置。

```text
io.ddd4j.{framework}
├── annotation/               按需    DDD 组合注解与框架元注解适配
├── aspect/                   按需    框架切面和拦截适配
├── command/                  必备    命令总线、执行器发现与分派入口
├── config/                   按需    框架配置与跨职责装配
├── context/                  按需    容器上下文、作用域及清理
├── event/                    必备    领域事件发布、处理器注册、消息编解码
├── extension/                按需    容器扩展及其生命周期回调
├── health/                   按需    框架原生健康检查适配
├── i18n/                     必备    消息提供器、语言解析与装配
├── module/                   按需    依赖注入模块及可选绑定
├── projection/               必备    投影服务装配、运行器适配、视图管理及启停
├── properties/               按需    配置属性与参数绑定
├── repository/               按需    确有必要的框架专属检查点仓储适配
├── scheduler/                必备    调度器、任务、调度句柄与取消
├── subject/                  必备    当前主体提供器及认证后端装配
└── Ddd4jXxxRuntime.java      按需    框架公开运行时入口，沿用原生接入方式
```

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须有实际实现或装配代码。允许由职责下的专属子包提供实现，如
   Guice 的 `scheduler/javalin`。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按确有差异的技术实现细分。禁止重新引入 `io.ddd4j.{framework}.cqrs` 或把旧
   `io.ddd4j.data` 包放回 Runtime。源码物理路径与 Java 包声明必须一致。
3. **可选能力有实现时必须归入对应目录。** 先区分能力实现与容器接线。单一职责的工厂、提供器、注册器放在对应职责下，框架级配置、属性、注入模块及扩展分别归
   `config`、`properties`、`module`、`extension`。迁包按 9.3 同步更新调用方以及 CDI、SPI 等原生注册点。当前未发布的类型直接迁移到目标包，并移除旧路径。
4. **禁止为对称补空目录或空实现。** 不用占位类、空接口、仅含包说明的目录或无实际作用的转发层凑齐结构。每种运行时都须支持接入持久检查点仓储，框架自有的适配归
   `repository`，外部提供的实现通过 SPI 或显式参数接入。只有框架原生健康检查适配才需要 `health`。
5. **通用工具优先复用 `ddd4j-kit`。** 先核对已有方法、编译依赖与行为差异。不能因 Spring 存在历史 `util` 就在其他 Runtime
   复制通用工具包。
6. **公共契约和公共算法归 `ddd4j-core`。** 命令路由、事件回放、投影处理等共同行为复用内核。运行时适配器只处理具体框架的发现、调用、代理和生命周期差异。
7. **持久化与中间件实现归对应能力模块。** 存储、映射、事件读取及检查点持久化优先归 `ddd4j-data`，消息交付、Inbox、Outbox 和
   broker 实现优先归 `ddd4j-mq`。HTTP、认证、缓存和日志也先检查相应适配模块。
8. **Runtime 聚焦框架适配、装配与生命周期。** 保留必要的事务入口、SPI 注册、调度与资源管理。根包优先保留使用方直接调用的启动入口。禁止为了类名或继承结构对称，强制
   Spring 新增运行时空壳或改变其他容器的启动方式。
9. **目录规则和核心契约纳入持续检查。** 目录变更同步核对布局脚本、共享契约、目标框架用例及 CI
   入口。新增强制规则涉及自动检查时，应补充对应断言，不能削弱原有门禁。第十节列出当前自动覆盖范围和人工审查项。

### 9.3 兼容路径与迁移约束

- 现有 `annotation/ddd`、`repository/jpa`、`repository/legacy`、`command/javalin`、`projection/javalin`、`scheduler/javalin`
  保留现有职责边界。历史差异与迁移目标见第八节。已有兼容路径不能作为其他模块继续复制相同差异的理由。
- `delivery`、`util` 属于现有 Spring 特有目录。访问日志确属运行时且没有合适扩展可承接时，可按第八节使用专用 `logging`
  包。标准树之外的专属目录须说明实际能力、为什么现有模块和目录无法承接，并同步记录适用范围。
- 迁移包或公开类型前，查清模块内外消费者、框架扫描、反射和 SPI 加载路径。同步更新生产与测试源码、示例、消费者
  import、显式扫描包、反射类名、服务注册文件、相关文档和检查规则。
-
保持配置键、公开方法与构造参数、事务语义、事件分发方式、线程及资源所有权。不得随包名改动重命名配置键。完整类名变化会影响外部应用，按[包迁移说明](../REFACTOR_MIGRATION.md)
列明引用更新和重新编译要求，不承诺旧包二进制兼容。

## 十、治理结论与验证范围

七种运行时已具备六项共同职责，剩余差异主要来自容器机制、自有适配能力和既有公开路径。以 Micronaut、Vert.x、Helidon、Dropwizard
的精简结构作为职责划分参考，同时保留 Spring、Guice、Quarkus 必要的容器能力。后续评审分别回答三个问题。

| 审查方向   | 通过条件                                                                                                 |
|------------|----------------------------------------------------------------------------------------------------------|
| 目录规范   | 新实现符合第九节，目录对应实际职责，公开入口、历史路径与新增路径的处理有依据                             |
| 职责边界   | 已核对内核、工具、存储、消息等模块的现有能力，运行时只保留必要框架适配。历史能力迁移有消费者和兼容性依据 |
| 运行时能力 | 能从入口追到真实注册点，区分默认与可选装配，核实健康检查、命令发现、调度、事务、启动失败和关闭行为       |

### 10.1 现有自动检查与人工审查

[布局检查脚本](../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../.github/workflows/verify.yml)
。它检查七个生产模块的六个公共目录、Spring／Guice／Quarkus 的已有仓储、可选一级目录与根包类型、Guice Module 的实际包位置、Helidon
的 CDI 观察方法与服务声明、关键装配类和兼容路径、按类名匹配的职责归属、空目录及仅含包说明的目录、旧包残留和生产与测试源码的物理路径与包声明。

脚本不能判断每个类是否有实际行为、是否重复实现其他模块的能力，也不能证明框架运行时完成了注册。审查时按第八、九节逐项核对这些内容。公共行为由
testkit 和消费者契约覆盖，真实容器的发现、资源所有权和销毁顺序依照各子模块指南验证。

### 10.2 按影响范围选择验证

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录或包迁移涉及布局检查时使用以下命令。

```sh
python3 -m unittest scripts/test_runtime_package_layout.py
```

只改一个运行时，按第一节对应模块指引选择行为用例。变更共享契约或跨容器实现时，覆盖受影响的消费者与框架入口。整组 Maven
验证使用以下命令。

```sh
./mvnw -pl ddd4j-runtime -am verify
```
