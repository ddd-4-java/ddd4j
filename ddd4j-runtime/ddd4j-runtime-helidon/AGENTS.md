# ddd4j-runtime-helidon

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 新增实现、移动包和审查目录时按本节执行。迁包时按 9.3
同步更新引用和原生注册点。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、Helidon 的架构定位与边界

Helidon MP 的 CDI 扩展、配置与显式投影。Helidon MP 依赖 CDI Extension 的发现和生命周期，SE
由应用显式创建组件。两条入口共享核心契约，装配方式与资源所有权分别核实。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主 API。MP
扩展入口见 [Ddd4jHelidonExtension](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)
，依赖与作用域见[模块 POM](pom.xml)。命令路由与投影算法复用 `ddd4j-core`，本模块负责容器适配及资源管理。

```mermaid
flowchart TB
    App["Helidon MP 或 SE 应用"] --> Entry["CDI Extension 或显式工厂"]
    Entry --> Basic["Ddd4jHelidonRuntime 与核心 SPI"]
    Entry -.-> Projection["可选的持久投影与调度"]
    Basic --> Core["ddd4j-core 契约与公共算法"]
    Projection --> Core
```

### CDI 部署完成后如何组装与回收

[Ddd4jHelidonExtension.start](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)
观察
`AfterDeploymentValidation`。[HelidonBeanResolver](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/HelidonBeanResolver.java)
帮它选择 CDI Bean，已有 `CommandBus` 会被采用，否则以发现的命令执行器构建默认总线。扩展注册
readiness，启动 [Ddd4jHelidonRuntime](src/main/java/io/ddd4j/helidon/Ddd4jHelidonRuntime.java)
，再按显式配置启动视图管理器。任一步失败都会进入该扩展的停止路径。

CDI 查到的 Bean 引用及其创建上下文由扩展按生命周期管理。请求主体则在请求发生时查找。修改扩展发现、默认实现或关闭逻辑时，沿这条部署链找所有者。HTTP
请求与响应的成对清理可对照 [Ddd4jHelidonResponseFilter](../../ddd4j-web/ddd4j-web-helidon/src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonResponseFilter.java)
，其生命周期只覆盖一次请求。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.helidon](src/main/java/io/ddd4j/helidon/)
。下表用于定位当前实现。新增代码的归属与保留路径见[第九节](#runtime-layout-standard)。

| 修改范围           | 源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                                        | 先确认的行为                                                                             |
|--------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| CDI 回调与引用管理 | [Ddd4jHelidonExtension](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)、[HelidonBeanResolver](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/HelidonBeanResolver.java)                              | 按部署解析原始及泛型 Bean 并去重。扩展停止或启动失败时取回本次持有的创建上下文，逐一释放 |
| MP 容器入口        | [Ddd4jHelidonExtension](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)、[Ddd4jHelidonConfig](src/main/java/io/ddd4j/helidon/Ddd4jHelidonConfig.java)                                                                                                                                                                | 核实服务注册、配置键及 CDI 启停阶段                                                      |
| 运行时与命令       | [Ddd4jHelidonRuntime](src/main/java/io/ddd4j/helidon/Ddd4jHelidonRuntime.java)、[HelidonCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/command/HelidonCommandBus.java)                                                                                                                                                                        | 区分 CDI 中已有总线与独立工厂                                                            |
| 显式投影           | [HelidonProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/projection/HelidonProjectionViewManager.java)、[HelidonProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/scheduler/HelidonProjectionScheduler.java) | 核实视图来源、持久位置和调度所有权                                                       |
| 就绪检查           | [HelidonReadinessHealthCheck](src/main/java/io/ddd4j/helidon/health/HelidonReadinessHealthCheck.java)                                                                                                                                                                                                                                                                                                                                                           | 核实扩展登记的注册表和实际健康报告                                                       |

## 三、本模块的六项职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                    | 本模块源码                                                                                                                                                                                                                        |
|--------------|------------------------------------------------------|-----------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus` | [HelidonCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/command/HelidonCommandBus.java)                          |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`            | [HelidonDomainEventPublisher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/event/HelidonDomainEventPublisher.java)        |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                    | [HelidonI18nProvider](src/main/java/io/ddd4j/helidon/i18n/HelidonI18nProvider.java)                                                                                                                                               |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner` | [HelidonProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/projection/HelidonProjectionViewManager.java) |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器       | [HelidonProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/scheduler/HelidonProjectionScheduler.java)      |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                 | [HelidonSubjectProvider](src/main/java/io/ddd4j/helidon/subject/HelidonSubjectProvider.java)                                                                                                                                      |

MP 通过 BeanManager 的 CDI 事件能力发布领域事件，SE 路径按实际工厂与应用接线核实。

- `HelidonI18nProvider` 按请求语言查询 `i18n/messages`，参数采用 printf 格式，缺少翻译时返回原键。
- `HelidonSubjectProvider` 优先取得请求中的认证身份，再使用配置的后端。默认启动保留内存认证能力，应用提供的认证后端优先。
- 投影管理器负责视图生命周期，调度器负责提交、取消和释放自有任务。从装配入口确认实际启用的任务和资源所有者。

## 四、Helidon 的装配入口与生命周期

MP
通过 [Ddd4jHelidonExtension](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtension.java)
接入 CDI
生命周期，由 [Extension 服务文件](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/resources/META-INF/services/jakarta.enterprise.inject.spi.Extension)
注册。运行时装配、启动与释放逻辑均在 `extension`。根包还保留 `Ddd4jHelidonConfig` 与 `Ddd4jHelidonRuntime`。

MP 使用 `ddd4j.cqrs.projection.enabled=true` 显式启用投影并提供事件来源、持久位置和视图。SE
保留公开工厂和应用手动接线。扩展启动失败时释放已取得的引用，关闭多个资源时保留首个失败并继续释放余项。移动扩展类时必须同步
SPI 文件中的完整类名。

运行时对象见 [Ddd4jHelidonRuntime](src/main/java/io/ddd4j/helidon/Ddd4jHelidonRuntime.java)
。核对初始化、资源持有和关闭时，沿该对象追到调用方，区分容器托管的资源和应用传入的资源。

`AfterBeanDiscovery` 阶段注册就绪状态和可选投影能力。`AfterDeploymentValidation` 阶段取得所需 Bean、启动运行时与显式投影。
`BeforeShutdown` 阶段停止并释放已取得的引用。SE 入口由应用完成相应接线与关闭，不能把 MP 的自动发现当作 SE 的默认行为。

## 五、检查点仓储与投影装配

启用持久投影时，MP 从 CDI 解析应用提供的持久 `ProjectionPositionRepository`，SE 由应用在创建投影组件时接线。

MP 显式设置 `ddd4j.cqrs.projection.enabled=true` 后，检查应用提供的事件来源、持久位置与业务视图。SE
由应用手动装配并管理生命周期。启动失败要回滚已取得的运行时引用，关闭多个资源时保留首个失败并继续释放其余资源。

相关实现见 [Ddd4jHelidonRuntime](src/main/java/io/ddd4j/helidon/Ddd4jHelidonRuntime.java)、[HelidonProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/projection/HelidonProjectionViewManager.java)、[HelidonProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/main/java/io/ddd4j/helidon/scheduler/HelidonProjectionScheduler.java)。

```mermaid
flowchart TB
    A["MP 显式启用投影"] --> B["取得 EventChunkReader 与 ProjectionPositionRepository"]
    B --> C["校验事件来源和持久位置，收集视图"]
    C --> D["创建运行器、调度器和视图管理器"]
    D --> E["部署验证后启动，关闭时释放持有的引用"]
    B -->|依赖缺失| F["缺失依赖时启动失败，回滚已取得的资源"]
```

只启用基础运行时无需位置仓储。显式启用后，缺少读取器或仓储应使原生启动失败，不能以空读取器或内存位置替代。若投影启动中途失败，回滚已启动的运行时并释放引用。

核对检查点时区分单实例同一 `streamId` 的互斥、视图与位置的事务一致性、跨实例协调三件事。持久化保证取决于本次装配的仓储和提交路径。

## 六、就绪状态与原生健康检查

核实 `Ddd4jHelidonRuntime` 所持注册表与 `HelidonReadinessHealthCheck` 的关联。MP 通过真实服务器启动确认发现，SE
需要核实应用如何注册检查。本模块的原生适配见 [HelidonReadinessHealthCheck](src/main/java/io/ddd4j/helidon/health/HelidonReadinessHealthCheck.java)。

MP 通过 `registerReadinessRegistry(...)` 暴露注册表。核对原生健康检查的就绪和不可用映射，避免报告泄露底层异常。SE
由应用决定如何暴露检查结果。

## 七、命令总线与容器语义

`HelidonCommandBus` 可由显式工厂提供或通过 ServiceLoader 发现执行器。MP 扩展可直接装配 `DefaultCommandBus`
，排查缺失路由时先确认实际使用的入口和执行器来源。

| 接入入口 | 总线实现            | 发现和分派方式                                                                                      |
|----------|---------------------|-----------------------------------------------------------------------------------------------------|
| Helidon  | `HelidonCommandBus` | 继承 `DefaultCommandBus`，支持显式装配和 ServiceLoader 发现。MP 的 CDI 扩展还可直接装配内核默认总线 |

[DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。

先核实 CDI 中是否已有 `CommandBus`。没有可用总线时，扩展可以使用发现到的执行器创建内核默认总线。显式入口的服务发现与 MP 的
CDI 查询各有独立来源，不能只看一个构造器。

## 八、目录归属、待治理事项与兼容边界

- 保留根包 `Ddd4jHelidonConfig` 和 `Ddd4jHelidonRuntime` 公开入口。CDI 扩展及其观察方法归 `extension`。新增框架配置归
  `config`，新增容器扩展归 `extension`。
- 迁移 CDI 扩展时同步更新 `META-INF/services/jakarta.enterprise.inject.spi.Extension`，保留原服务接口与配置键，并检查 MP
  实际启动。
- SE 显式工厂和 MP 发现机制分开维护。位置存储来自应用，避免强制引入 ORM。

上述历史路径在明确迁移前保留。修改逻辑时不要顺带移动公开类型、重命名配置键或改变资源所有权。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

本节落实[上级目录标准](../AGENTS.md#runtime-layout-standard)
，适用于本模块新增类、包迁移与代码审查。生产根包为 [io.ddd4j.helidon](src/main/java/io/ddd4j/helidon/)，测试源码以
`src/test/java` 为根，目录与包名一致。

### 9.1 本模块目录树

```text
io.ddd4j.helidon
├── command/        必备    命令总线与执行器接入
├── event/          必备    领域事件发布与处理
├── extension/      已有    CDI 生命周期观察、Bean 解析与引用跟踪
├── health/         已有    原生就绪检查
├── i18n/           必备    国际化提供器与消息装配
├── projection/     必备    视图管理、投影服务和启停
├── scheduler/      必备    任务提交、调度与取消
└── subject/        必备    主体提供器和身份接入
```

「必备」表示必须有真实实现或装配。「已有」记录本模块实际使用的专属目录，迁移要求见 9.3。根包公开入口包括 `Ddd4jHelidonConfig`和
`Ddd4jHelidonRuntime`。

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须包含有实际职责的实现或装配代码。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按必要的技术差异细分。不得恢复 `io.ddd4j.helidon.cqrs` 或把旧
   `io.ddd4j.data` 包放回本模块。
3. **按职责放置可选实现。** 容器扩展归 `extension`，框架配置归 `config`，原生健康检查归 `health`。SPI 服务入口指向
   `extension` 中的扩展，根包保留公开配置和 Runtime。启用持久投影时必须解析到应用提供的持久检查点仓储。
4. **不以占位代码补目录。** 不创建空包、仅含包说明的职责目录、无实际行为的转发类或空接口。新增专属目录时说明现有职责包无法承接的具体原因。
5. **通用操作优先复用 `ddd4j-kit`。** 先确认本模块已有依赖和现成 API 的语义，保留依赖本框架的行为差异。
6. **公共契约与算法归 `ddd4j-core`。** 命令路由、回放和投影算法复用内核。本模块保留发现、调用、作用域及生命周期适配。
7. **存储与消息实现归对应能力模块。** 从应用接收位置仓储与事件读取器，持久化实现优先归 `ddd4j-data`。消息交付算法优先归
   `ddd4j-mq`。
8. **保留原生装配方式。** 扩展迁移必须同步 `META-INF/services/jakarta.enterprise.inject.spi.Extension` 中的完整类名。保持
   MP 配置键、SE 显式工厂与资源释放次序，实际服务器启动后再确认发现成功。
9. **目录和行为契约持续检查。** 新增或移动实现时同步核对布局检查、对应的契约用例和 CI 入口。不得为通过检查删除断言或放宽原有门槛。

### 9.3 兼容路径与迁移约束

- 第八节列出的现有入口与历史子包在明确迁移前继续保留。目录规范自身不授权改变公开类名、配置键或构造参数。
- 移动类型时同步核对生产与测试源码、消费者 import、示例、扫描包、反射类名和 SPI
  资源。按[迁移说明](../../REFACTOR_MIGRATION.md)记录外部应用需更新的引用与重新编译要求。
- 审查变更前后线程、异常、资源所有权和关闭顺序。通过静态目录检查不能证明容器注册与运行时行为正确。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。改发现或配置时通过服务器启动验证 CDI
注册。另查 SE 公开工厂以及显式投影启动失败后的回滚和多资源关闭顺序。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围       | 用例入口                                                                                                                                                                                                                                                                                                                                                                                                                                             | 需要验证的行为                          |
|----------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------|
| 扩展生命周期   | [Ddd4jHelidonExtensionTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/extension/Ddd4jHelidonExtensionTest.java)、[HelidonServerBootTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/HelidonServerBootTest.java)                 | 原生发现、已有 Bean、失败回滚与清理顺序 |
| 配置和持久投影 | [Ddd4jHelidonConfigTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/Ddd4jHelidonConfigTest.java)、[HelidonExplicitProjectionTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/HelidonExplicitProjectionTest.java)                 | 缺少配置和显式启用但无存储的场景        |
| 命令与事件     | [HelidonCommandBusTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/command/HelidonCommandBusTest.java)、[HelidonDomainEventPublisherTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/event/HelidonDomainEventPublisherTest.java) | 执行器来源和领域事件交付                |
| 运行时与健康   | [Ddd4jHelidonRuntimeTest](src/test/java/io/ddd4j/helidon/Ddd4jHelidonRuntimeTest.java)、[Ddd4jHelidonReadinessHealthCheckTest](src/test/java/io/ddd4j/helidon/health/Ddd4jHelidonReadinessHealthCheckTest.java)                                                                                                                                                                                                                                      | 默认贡献者与报告映射                    |
| 投影契约       | [HelidonCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/projection/HelidonCqrsRuntimeContractTest.java)                                                                                                                                                                                                                | 检查点、调度与视图启停                  |

### 10.2 目录与消费方检查

[布局脚本](../../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../../.github/workflows/verify.yml)
，检查本模块六项必备职责、部分类型归属、空目录、旧包残留与物理路径。第九节中的职责边界、容器发现和资源所有权还需结合源码与本模块用例判断。

调整公开依赖时核对[本模块独立消费 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/helidon/new/pom.xml)
，避免聚合工程的测试类路径掩盖遗漏。

### 10.3 验证命令

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录迁移时使用
`python3 -m unittest scripts/test_runtime_package_layout.py`。代码变更先选取上表对应的用例，以下保留常用定向回归与整模块验证命令。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-helidon -am -Dtest=Ddd4jHelidonExtensionTest,HelidonServerBootTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-helidon -am verify
```
