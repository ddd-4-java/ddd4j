# ddd4j-runtime-micronaut

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 新增实现、移动包和审查目录时按本节执行。迁包时按 9.3
同步更新引用和原生注册点。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、Micronaut 的架构定位与边界

Micronaut Bean 工厂、投影调度及启停。通过 BeanContext、条件工厂和销毁回调管理能力。区分未启用投影的基础上下文、默认 Bean
和应用提供的替代 Bean。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主 API。Bean
工厂见 [Ddd4jMicronautFactory](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautFactory.java)
，依赖与作用域见[模块 POM](pom.xml)。命令路由与投影算法复用 `ddd4j-core`，本模块负责容器适配及资源管理。

```mermaid
flowchart TB
    App["Micronaut BeanContext"] --> Entry["Ddd4jMicronautFactory"]
    App --> Basic["命令、事件、主体与国际化条件工厂"]
    Basic --> Entry
    App -.-> Projection["MicronautProjectionFactory 与调度器"]
    Projection -.-> Entry
    Basic --> Core["ddd4j-core 契约与公共算法"]
    Projection --> Core
```

### Bean 工厂在哪里决定启动投影

[Ddd4jMicronautFactory.runtime](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautFactory.java) 从 BeanContext 取得核心服务及
readiness 贡献者，先校验显式投影配置，仅在开启时解析 `ViewManager`
，然后创建并启动 [Ddd4jMicronautRuntime](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautRuntime.java)。[Ddd4jMicronautRuntime.start](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautRuntime.java)
先启动可选 manager，再注册核心服务和主体。中途失败会走关闭路径并保留原始错误。

[MicronautCommandFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/command/MicronautCommandFactory.java)
负责向容器提供命令总线与注册表。排查命令没有匹配执行器应从工厂及注册来源查起，投影启动失败则看显式配置和 manager 的依赖。HTTP
请求线程上的身份传播由 Web 模块处理，不在这些单例工厂里缓存。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.micronaut](src/main/java/io/ddd4j/micronaut/)
。下表用于定位当前实现。新增代码的归属与保留路径见[第九节](#runtime-layout-standard)。

| 修改范围       | 源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                     | 先确认的行为                                                                               |
|----------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------|
| 默认命令与事件 | [MicronautCommandFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/command/MicronautCommandFactory.java)、[MicronautEventFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/event/MicronautEventFactory.java)                                 | 分别检查注册表、总线和发布器是否缺失。应用提供其中一个 Bean 时，其他默认 Bean 仍按条件装配 |
| 基础 Bean      | [Ddd4jMicronautFactory](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautFactory.java)、[Ddd4jMicronautRuntime](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautRuntime.java)                                                                                                                                                                                                                                                                                                   | 检查启动、就绪注册表和销毁回调顺序                                                         |
| 消息与身份     | [MicronautI18nFactory](src/main/java/io/ddd4j/micronaut/i18n/MicronautI18nFactory.java)、[MicronautSubjectFactory](src/main/java/io/ddd4j/micronaut/subject/MicronautSubjectFactory.java)                                                                                                                                                                                                                                                                                    | 跟随各自能力检查容器消息源和认证后端                                                       |
| 投影 Bean      | [MicronautProjectionFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionFactory.java)、[MicronautProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionViewManager.java) | 先检查开关，再检查候选 Bean                                                                |
| 调度与健康     | [MicronautProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/scheduler/MicronautProjectionScheduler.java)、[MicronautReadinessHealthIndicator](src/main/java/io/ddd4j/micronaut/health/MicronautReadinessHealthIndicator.java)                                                                                                                    | 核实重调度、关闭和就绪状态                                                                 |

## 三、本模块的六项职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                    | 本模块源码                                                                                                                                                                                                                                |
|--------------|------------------------------------------------------|-----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus` | [MicronautCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/command/MicronautCommandBus.java)                          |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`            | [MicronautDomainEventPublisher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/event/MicronautDomainEventPublisher.java)        |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                    | [MicronautI18nProvider](src/main/java/io/ddd4j/micronaut/i18n/MicronautI18nProvider.java)                                                                                                                                                 |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner` | [MicronautProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionViewManager.java) |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器       | [MicronautProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/scheduler/MicronautProjectionScheduler.java)      |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                 | [MicronautSubjectProvider](src/main/java/io/ddd4j/micronaut/subject/MicronautSubjectProvider.java)                                                                                                                                        |

通过 Micronaut 事件发布机制分发，检查默认发布器与用户提供的 Bean 是否符合条件装配规则。

- `MicronautI18nProvider` 按请求语言查询 `i18n/messages`，参数采用 printf 格式，缺少翻译时返回原键。同时保留容器消息源的接入。
- `MicronautSubjectProvider` 优先取得请求中的认证身份，再使用配置的后端。默认启动保留内存认证能力，应用提供的认证后端优先。
- 投影管理器负责视图生命周期，调度器负责提交、取消和释放自有任务。从装配入口确认实际启用的任务和资源所有者。

## 四、Micronaut 的装配入口与生命周期

[Ddd4jMicronautFactory](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautFactory.java) 负责运行时启动、就绪注册表和关闭回调。
`command/MicronautCommandFactory` 与 `event/MicronautEventFactory` 通过 `@Requires(missingBeans = …)`
提供缺省命令注册表、总线与事件发布器。国际化、主体和投影工厂也保留在各自的职责包。

[MicronautProjectionFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionFactory.java)
受 `ddd4j.cqrs.projection.enabled=true`
控制。启用时由应用提供唯一的真实事件读取器和持久位置仓储，按条件装配服务、运行器、调度器和管理器。未启用时基础上下文仍可建立。注意首次提交、后续任务交错及部分启动失败时的资源释放和
SPI 恢复。

运行时对象见 [Ddd4jMicronautRuntime](src/main/java/io/ddd4j/micronaut/Ddd4jMicronautRuntime.java)
。核对初始化、资源持有和关闭时，沿该对象追到调用方，区分容器托管的资源和应用传入的资源。

运行时启动时先处理可选的视图管理器，再登记核心 SPI 与主体。出现部分启动失败时检查已启动视图是否停止、已有注册是否恢复。清理异常不能覆盖原始启动异常，同一异常对象重复出现时要保留原对象。

## 五、检查点仓储与投影装配

启用持久投影时，应用须在 BeanContext 提供一个持久 `ProjectionPositionRepository`。默认投影工厂使用这个 Bean 装配共享投影服务。

关闭 `ddd4j.cqrs.projection.enabled` 时基础上下文仍能建立。启用时由应用提供唯一的真实事件读取器与持久位置仓储。核实
`@Requires` 条件、调度器的 `shutdown` 与管理器的 `stop` 回调，覆盖部分启动失败时的资源回收。

相关实现见 [MicronautProjectionFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionFactory.java)、[MicronautProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/projection/MicronautProjectionViewManager.java)、[MicronautProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/scheduler/MicronautProjectionScheduler.java)。

```mermaid
flowchart TB
    A["启用 ddd4j.cqrs.projection.enabled"] --> B["解析实际位置仓储、事件读取器及用户 Bean"]
    B --> C["按缺失条件提供服务、运行器和调度器"]
    C --> D["视图管理器启动并提交首个任务"]
    D --> E["下一次任务接管句柄，关闭时取消并释放"]
    D -->|启动失败| F["部分启动失败时停止视图、恢复注册并保留原始异常"]
```

分别检查 `ProjectionService`、`ProjectionRunner`、`ViewScheduler` 和 `ViewManager` 的 `missingBeans`
条件。首次提交返回时，任务可能已运行并安排下一次执行。旧 Future 不能覆盖新句柄，否则停止操作可能取消错误的任务。

核对检查点时区分单实例同一 `streamId` 的互斥、视图与位置的事务一致性、跨实例协调三件事。持久化保证取决于本次装配的仓储和提交路径。

## 六、就绪状态与原生健康检查

由 `Ddd4jMicronautRuntime` 维护注册表，`MicronautReadinessHealthIndicator` 负责容器健康检查。核实启停期间的注册表状态以及容器关闭后先前
SPI
的恢复。本模块的原生适配见 [MicronautReadinessHealthIndicator](src/main/java/io/ddd4j/micronaut/health/MicronautReadinessHealthIndicator.java)。

检查就绪与不可用两种状态映射。对外指示器不应泄露内部失败详情。部分启动失败时同时核对视图清理和服务注册恢复。

## 七、命令总线与容器语义

在 BeanContext 中取得执行器并交给公共路由。变更工厂条件时核实应用提供的 Bean、默认 Bean 的唯一性以及未启用投影时的命令接入。

| 接入入口  | 总线实现              | 发现和分派方式                                      |
|-----------|-----------------------|-----------------------------------------------------|
| Micronaut | `MicronautCommandBus` | 继承 `DefaultCommandBus`，从 BeanContext 取得执行器 |

[DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。

排查时分别检查执行器集合、`CommandBus` 的实际 Bean 和缺失 Bean 条件。基础上下文不能依赖投影开关或持久位置仓储才能创建。

## 八、目录归属、待治理事项与兼容边界

- `MicronautCommandFactory`、`MicronautEventFactory`、`MicronautI18nFactory`、`MicronautSubjectFactory`、
  `MicronautProjectionFactory` 跟随各自职责包。避免为统一工厂后缀将它们移到根包。
- 持久位置由外部 SPI 提供，不创建 `repository`。保留 `health` 下的原生健康指示器，不能仅凭装配了注册表认定检查已发布。
- 保留 `Ddd4jMicronautRuntime` 的公开入口与销毁回调，部分启动失败时释放已创建的资源并恢复原有 SPI。

上述历史路径在明确迁移前保留。修改逻辑时不要顺带移动公开类型、重命名配置键或改变资源所有权。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

本节落实[上级目录标准](../AGENTS.md#runtime-layout-standard)
，适用于本模块新增类、包迁移与代码审查。生产根包为 [io.ddd4j.micronaut](src/main/java/io/ddd4j/micronaut/)，测试源码以
`src/test/java` 为根，目录与包名一致。

### 9.1 本模块目录树

```text
io.ddd4j.micronaut
├── command/        必备    命令总线与执行器接入
├── event/          必备    领域事件发布与处理
├── health/         已有    原生就绪检查
├── i18n/           必备    国际化提供器与消息装配
├── projection/     必备    视图管理、投影服务和启停
├── scheduler/      必备    任务提交、调度与取消
└── subject/        必备    主体提供器和身份接入
```

「必备」表示必须有真实实现或装配。「已有」记录本模块实际使用的专属目录，迁移要求见 9.3。根包公开入口包括
`Ddd4jMicronautFactory`、`Ddd4jMicronautRuntime`。

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须包含有实际职责的实现或装配代码。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按必要的技术差异细分。不得恢复 `io.ddd4j.micronaut.cqrs` 或把旧
   `io.ddd4j.data` 包放回本模块。
3. **按职责放置可选实现。** 框架级入口保留在根包。`MicronautCommandFactory`、`MicronautEventFactory`、
   `MicronautI18nFactory`、`MicronautSubjectFactory`、`MicronautProjectionFactory` 各归本职责包。原生指示器归 `health`
   ，外部仓储不在本模块复制。
4. **不以占位代码补目录。** 不创建空包、仅含包说明的职责目录、无实际行为的转发类或空接口。新增专属目录时说明现有职责包无法承接的具体原因。
5. **通用操作优先复用 `ddd4j-kit`。** 先确认本模块已有依赖和现成 API 的语义，保留依赖本框架的行为差异。
6. **公共契约与算法归 `ddd4j-core`。** 命令路由、回放和投影算法复用内核。本模块保留发现、调用、作用域及生命周期适配。
7. **存储与消息实现归对应能力模块。** 从应用接收位置仓储与事件读取器，持久化实现优先归 `ddd4j-data`。消息交付算法优先归
   `ddd4j-mq`。
8. **保留原生装配方式。** 移动工厂或管理器时核实 Bean 条件、应用替代能力及注解处理结果，保留
   `ddd4j.cqrs.projection.enabled`、视图 `stop` 与调度器 `shutdown` 回调。
9. **目录和行为契约持续检查。** 新增或移动实现时同步核对布局检查、对应的契约用例和 CI 入口。不得为通过检查删除断言或放宽原有门槛。

### 9.3 兼容路径与迁移约束

- 第八节列出的现有入口与历史子包在明确迁移前继续保留。目录规范自身不授权改变公开类名、配置键或构造参数。
- 移动类型时同步核对生产与测试源码、消费者 import、示例、扫描包、反射类名和 SPI
  资源。按[迁移说明](../../REFACTOR_MIGRATION.md)记录外部应用需更新的引用与重新编译要求。
- 审查变更前后线程、异常、资源所有权和关闭顺序。通过静态目录检查不能证明容器注册与运行时行为正确。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。调度器覆盖初次任务提交与后续任务交错。启停覆盖部分启动失败和正常关闭，分别检查视图资源释放与先前
SPI 恢复。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围   | 用例入口                                                                                                                                                                                                                                             | 需要验证的行为                     |
|------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------|
| 运行时启停 | [Ddd4jMicronautRuntimeTest](src/test/java/io/ddd4j/micronaut/Ddd4jMicronautRuntimeTest.java)                                                                                                                                                         | 部分启动失败、清理异常及原异常身份 |
| 投影调度   | [MicronautProjectionSchedulerRaceTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-micronaut/src/test/java/io/ddd4j/micronaut/scheduler/MicronautProjectionSchedulerRaceTest.java) | 首个 Future 不覆盖已重新安排的任务 |
| CQRS 契约  | [MicronautCqrsRuntimeContractTest](src/test/java/io/ddd4j/micronaut/projection/MicronautCqrsRuntimeContractTest.java)                                                                                                                                | 命令、位置读写和管理器状态         |
| 就绪指示器 | [Ddd4jMicronautReadinessHealthIndicatorTest](src/test/java/io/ddd4j/micronaut/health/Ddd4jMicronautReadinessHealthIndicatorTest.java)                                                                                                                | 就绪、不可用与报告内容             |

### 10.2 目录与消费方检查

[布局脚本](../../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../../.github/workflows/verify.yml)
，检查本模块六项必备职责、部分类型归属、空目录、旧包残留与物理路径。第九节中的职责边界、容器发现和资源所有权还需结合源码与本模块用例判断。

调整公开依赖时核对[本模块独立消费 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/micronaut/new/pom.xml)
，避免聚合工程的测试类路径掩盖遗漏。

### 10.3 验证命令

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录迁移时使用
`python3 -m unittest scripts/test_runtime_package_layout.py`。代码变更先选取上表对应的用例，以下保留常用定向回归与整模块验证命令。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-micronaut -am -Dtest=MicronautProjectionSchedulerRaceTest,MicronautCqrsRuntimeContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-micronaut -am verify
```
