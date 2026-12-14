# ddd4j-runtime-dropwizard

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 新增实现、移动包和审查目录时按本节执行。迁包时按 9.3
同步更新引用和原生注册点。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、Dropwizard 的架构定位与边界

Dropwizard Bundle 的资源注册、就绪检查与关闭。Bundle 将应用提供的资源注册到 `Environment`，通过 Managed
管理运行时启停和关闭，原生健康检查单独注册。保留公开 Bundle 接入方式和外部资源所有权。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主 API。Bundle
入口见 [Ddd4jBundle](src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java)，依赖与作用域见[模块 POM](pom.xml)。命令路由与投影算法复用
`ddd4j-core`，本模块负责容器适配及资源管理。

```mermaid
flowchart TB
    App["Dropwizard 应用"] --> Entry["Ddd4jBundle 与 Environment"]
    Entry --> Basic["注册资源和就绪检查"]
    Entry -.-> Projection["Managed 托管运行时与可选投影"]
    Basic --> Core["ddd4j-core 契约与公共算法"]
    Projection --> Core
```

### Bundle 组装，Environment 管启停

[Ddd4jBundle.run](src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java)
用宿主传入的监听器和执行器组装发布器、命令总线和主体。启用投影时由 [DropwizardProjectionFactory.create](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/projection/DropwizardProjectionFactory.java)
创建视图管理器。随后它把 `ddd4j-readiness` 注册到
healthChecks，并把 [Ddd4jDropwizardRuntime](src/main/java/io/ddd4j/dropwizard/Ddd4jDropwizardRuntime.java) 交给
`environment.lifecycle().manage`。此时 Bundle 已组装完毕，实际启停由 Dropwizard 生命周期驱动。

添加外部依赖时，在 Bundle 入口表明谁提供、谁关闭。添加命令时，把执行器交给现有集合。Jersey 资源和 HTTP
过滤器由 [Ddd4jDropwizardWebBundle](../../ddd4j-web/ddd4j-web-dropwizard/src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardWebBundle.java)
注册，调用业务和管理运行时各有自己的安装入口。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.dropwizard](src/main/java/io/ddd4j/dropwizard/)
。下表用于定位当前实现。新增代码的归属与保留路径见[第九节](#runtime-layout-standard)。

| 修改范围     | 源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | 先确认的行为                                                                                                     |
|--------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------|
| 持久投影装配 | [DropwizardProjectionFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/projection/DropwizardProjectionFactory.java)                                                                                                                                                                                                                                                   | `withProjection(...)` 时校验依赖并保存视图快照，`run(...)` 时按 Environment 创建管理器，借用的调度器由调用方关闭 |
| 应用接入     | [Ddd4jBundle](src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java)、[Ddd4jDropwizardRuntime](src/main/java/io/ddd4j/dropwizard/Ddd4jDropwizardRuntime.java)                                                                                                                                                                                                                                                                                                                              | 从 Bundle.run 追到运行时注册和 Managed 启停                                                                      |
| 事件与命令   | [DropwizardDomainEventPublisher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/event/DropwizardDomainEventPublisher.java)、[DropwizardCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/command/DropwizardCommandBus.java)                            | 核实监听器、执行器集合与快照                                                                                     |
| 显式投影     | [DropwizardProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/projection/DropwizardProjectionViewManager.java)、[DropwizardProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/scheduler/DropwizardProjectionScheduler.java) | 检查创建时机和自有、借用调度资源的边界                                                                           |
| 访问日志     | [Ddd4jLogbackAccessRequestLogFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/Ddd4jLogbackAccessRequestLogFactory.java)、[Ddd4jLogbackAccessRequestLayout](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/Ddd4jLogbackAccessRequestLayout.java)          | 检查配置应用时机和外部类名引用                                                                                   |

## 三、本模块的六项职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                    | 本模块源码                                                                                                                                                                                                                                    |
|--------------|------------------------------------------------------|-----------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus` | [DropwizardCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/command/DropwizardCommandBus.java)                          |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`            | [DropwizardDomainEventPublisher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/event/DropwizardDomainEventPublisher.java)        |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                    | [DropwizardI18nProvider](src/main/java/io/ddd4j/dropwizard/i18n/DropwizardI18nProvider.java)                                                                                                                                                  |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner` | [DropwizardProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/projection/DropwizardProjectionViewManager.java) |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器       | [DropwizardProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/scheduler/DropwizardProjectionScheduler.java)      |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                 | [DropwizardSubjectProvider](src/main/java/io/ddd4j/dropwizard/subject/DropwizardSubjectProvider.java)                                                                                                                                         |

通过 `DropwizardDomainEventPublisher` 将事件交给已注册的监听器，按 Bundle 接收到的处理器集合检查注册。

- `DropwizardI18nProvider` 按请求语言查询 `i18n/messages`，参数采用 printf 格式，缺少翻译时返回原键。
- `DropwizardSubjectProvider` 优先取得请求中的认证身份，再使用配置的后端。默认启动保留内存认证能力，应用提供的认证后端优先。
- 投影管理器负责视图生命周期，调度器负责提交、取消和释放自有任务。从装配入口确认实际启用的任务和资源所有者。

## 四、Dropwizard 的装配入口与生命周期

[Ddd4jBundle](src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java) 通过 `withProjection(...)` 接收位置仓储、事件读取器和视图，在
`Environment` 中注册 `ddd4j-readiness`，将组装好的 `Ddd4jDropwizardRuntime` 交给 `lifecycle().manage(...)` 托管。保留
Bundle、健康检查和 Managed 的注册与关闭顺序。

`Ddd4jLogbackAccessRequestLayout` 和 `Ddd4jLogbackAccessRequestLogFactory`
当前位于根包。它们属于访问日志适配，后续按第八节评估归属，不能随包整理改变已有日志配置和类名引用。

运行时对象见 [Ddd4jDropwizardRuntime](src/main/java/io/ddd4j/dropwizard/Ddd4jDropwizardRuntime.java)
。核对初始化、资源持有和关闭时，沿该对象追到调用方，区分容器托管的资源和应用传入的资源。

`run(...)` 先处理访问日志配置，再装配事件发布器、主体、命令和可选投影管理器。随后注册健康检查并托管运行时。基础 Bundle 只登记一个
Managed，不创建投影线程。`runtime()` 在完成装配前允许为空。执行器、监听器及视图集合需要保留快照语义。

## 五、检查点仓储与投影装配

启用持久投影时，应用通过 `withProjection(...)` 提供持久 `ProjectionPositionRepository`，Bundle 按该绑定创建视图管理器。

显式读侧使用 `withProjection(...)` 传入位置仓储、读取器与视图。缺少 reader 或 repository
时应在分配资源、修改全局状态之前失败。创建投影管理器时核实调度器由应用提供还是由 Environment 创建。

相关实现见 [Ddd4jBundle](src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java)、[DropwizardProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/projection/DropwizardProjectionViewManager.java)、[DropwizardProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/scheduler/DropwizardProjectionScheduler.java)。

```mermaid
flowchart TB
    A["withProjection 接收仓储、读取器和视图"] --> B["先校验依赖并复制视图集合"]
    B --> C["Bundle.run 创建运行器及管理器"]
    C --> D["Managed 启动并注册视图任务"]
    D --> E["停止时等待已进入的投影任务完成，释放自有资源"]
    D -->|失败或取消| F["部分启动失败则取消已登记的任务并恢复原注册"]
```

持久入口拒绝 `InMemoryProjectionPositionRepository` 和 `NoopEventChunkReader`
。借用调度器时只撤销本运行时登记的任务，保留调用方调度器的可用性。自有调度器停止时需等待在途运行器完成位置保存，防止关闭后仍有任务写入。

核对检查点时区分单实例同一 `streamId` 的互斥、视图与位置的事务一致性、跨实例协调三件事。持久化保证取决于本次装配的仓储和提交路径。

## 六、就绪状态与原生健康检查

`environment.healthChecks().register(...)` 注册名为 `ddd4j-readiness` 的检查，数据来自装配后的运行时。对外区分就绪与不可用，报告不得泄露底层异常详情。生产类已改名为
`DropwizardReadinessHealthCheck`，现有测试类仍保留 `Ddd4j`
前缀。本模块的原生适配见 [DropwizardReadinessHealthCheck](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/health/DropwizardReadinessHealthCheck.java)。

在 `Environment` 中注册检查后，将同一个运行时交给生命周期管理器。保留外部名称 `ddd4j-readiness`。默认无贡献者、不可用报告、原始异常脱敏应分别核实。

## 七、命令总线与容器语义

命令执行器由应用或 Bundle 传入。检查集合的快照边界、执行器注册和运行时托管顺序，事务由具体调用入口管理。

| 接入入口   | 总线实现               | 发现和分派方式                                       |
|------------|------------------------|------------------------------------------------------|
| Dropwizard | `DropwizardCommandBus` | 继承 `DefaultCommandBus`，由应用或 Bundle 提供执行器 |

[DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。

`run(...)` 使用已接收的执行器创建 `DropwizardCommandBus`。拒绝集合中的空元素和冲突注册，保留执行器异常传播。对事务保证的判断必须沿实际应用调用入口确认。

## 八、目录归属、待治理事项与兼容边界

- `Ddd4jBundle` 和 `Ddd4jDropwizardRuntime` 保留根包入口。`health` 内的适配器复用注册表，保留对外检查名。
- `Ddd4jLogbackAccessRequestLayout`、`Ddd4jLogbackAccessRequestLogFactory` 为历史访问日志适配。先查日志扩展，确认仍需留在本模块时按专属
  `logging` 目录规则处理并核实外部配置。
- 外部检查点仓储不在本模块重复实现。调整 Bundle 接线时同时核实 Managed 注册与关闭顺序。

上述历史路径在明确迁移前保留。修改逻辑时不要顺带移动公开类型、重命名配置键或改变资源所有权。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

本节落实[上级目录标准](../AGENTS.md#runtime-layout-standard)
，适用于本模块新增类、包迁移与代码审查。生产根包为 [io.ddd4j.dropwizard](src/main/java/io/ddd4j/dropwizard/)，测试源码以
`src/test/java` 为根，目录与包名一致。

### 9.1 本模块目录树

```text
io.ddd4j.dropwizard
├── command/        必备    命令总线与执行器接入
├── event/          必备    领域事件发布与处理
├── health/         已有    原生就绪检查
├── i18n/           必备    国际化提供器与消息装配
├── projection/     必备    视图管理、投影服务和启停
├── scheduler/      必备    任务提交、调度与取消
└── subject/        必备    主体提供器和身份接入
```

「必备」表示必须有真实实现或装配。「已有」记录本模块实际使用的专属目录，迁移要求见 9.3。根包公开入口包括 `Ddd4jBundle`、
`Ddd4jDropwizardRuntime`。

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须包含有实际职责的实现或装配代码。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按必要的技术差异细分。不得恢复 `io.ddd4j.dropwizard.cqrs` 或把旧
   `io.ddd4j.data` 包放回本模块。
3. **按职责放置可选实现。** Bundle 和 Runtime 保留根包公开入口。`health` 只承载原生检查。仓储由调用方提供。访问日志如需调整归属，先检查已有日志扩展，再决定是否使用
   `logging`。
4. **不以占位代码补目录。** 不创建空包、仅含包说明的职责目录、无实际行为的转发类或空接口。新增专属目录时说明现有职责包无法承接的具体原因。
5. **通用操作优先复用 `ddd4j-kit`。** 先确认本模块已有依赖和现成 API 的语义，保留依赖本框架的行为差异。
6. **公共契约与算法归 `ddd4j-core`。** 命令路由、回放和投影算法复用内核。本模块保留发现、调用、作用域及生命周期适配。
7. **存储与消息实现归对应能力模块。** 从应用接收位置仓储与事件读取器，持久化实现优先归 `ddd4j-data`。消息交付算法优先归
   `ddd4j-mq`。
8. **保留原生装配方式。** 移动访问日志工厂、布局类或检查类前核对外部配置及类名引用。保留 `withProjection(...)`
   的返回值语义、健康检查名、Managed 注册及借用资源的所有权。
9. **目录和行为契约持续检查。** 新增或移动实现时同步核对布局检查、对应的契约用例和 CI 入口。不得为通过检查删除断言或放宽原有门槛。

### 9.3 兼容路径与迁移约束

- 第八节列出的现有入口与历史子包在明确迁移前继续保留。目录规范自身不授权改变公开类名、配置键或构造参数。
- 移动类型时同步核对生产与测试源码、消费者 import、示例、扫描包、反射类名和 SPI
  资源。按[迁移说明](../../REFACTOR_MIGRATION.md)记录外部应用需更新的引用与重新编译要求。
- 审查变更前后线程、异常、资源所有权和关闭顺序。通过静态目录检查不能证明容器注册与运行时行为正确。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。保留 Bundle
集合契约、启动前置校验、就绪与不可用两种报告，以及关闭时的资源释放。异常路径检查不得将内部细节写入对外报告。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围      | 用例入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                     | 需要验证的行为                                      |
|---------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------|
| Bundle 与资源 | [Ddd4jBundleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/test/java/io/ddd4j/dropwizard/Ddd4jBundleTest.java)、[Ddd4jBundleCollectionContractTest](src/test/java/io/ddd4j/dropwizard/Ddd4jBundleCollectionContractTest.java)                                                                                                                                                            | 缺失依赖前置失败、快照、单个 Managed 和部分启动回滚 |
| 运行时与就绪  | [Ddd4jDropwizardRuntimeTest](src/test/java/io/ddd4j/dropwizard/Ddd4jDropwizardRuntimeTest.java)、[Ddd4jDropwizardReadinessHealthCheckTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/test/java/io/ddd4j/dropwizard/health/Ddd4jDropwizardReadinessHealthCheckTest.java)                                                                                                                   | 原 SPI 恢复、不可用报告和异常脱敏                   |
| 事件与命令    | [DropwizardDomainEventPublisherTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/test/java/io/ddd4j/dropwizard/event/DropwizardDomainEventPublisherTest.java)、[DropwizardCommandBusTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/test/java/io/ddd4j/dropwizard/command/DropwizardCommandBusTest.java) | 监听器调用与命令路由                                |
| 投影与调度    | [DropwizardCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/test/java/io/ddd4j/dropwizard/projection/DropwizardCqrsRuntimeContractTest.java)                                                                                                                                                                                                                            | 停止时等待在途任务、重启及借用调度器可用性          |
| 日志配置      | [Ddd4jLogbackAccessRequestLogFactoryTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/test/java/io/ddd4j/dropwizard/Ddd4jLogbackAccessRequestLogFactoryTest.java)                                                                                                                                                                                                                           | 访问日志工厂的配置兼容性                            |

### 10.2 目录与消费方检查

[布局脚本](../../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../../.github/workflows/verify.yml)
，检查本模块六项必备职责、部分类型归属、空目录、旧包残留与物理路径。第九节中的职责边界、容器发现和资源所有权还需结合源码与本模块用例判断。

调整公开依赖时核对[本模块独立消费 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/dropwizard/new/pom.xml)
，避免聚合工程的测试类路径掩盖遗漏。

### 10.3 验证命令

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录迁移时使用
`python3 -m unittest scripts/test_runtime_package_layout.py`。代码变更先选取上表对应的用例，以下保留常用定向回归与整模块验证命令。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-dropwizard -am -Dtest=Ddd4jBundleCollectionContractTest,Ddd4jDropwizardReadinessHealthCheckTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-dropwizard -am verify
```
