# ddd4j-runtime-quarkus

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 新增实现、移动包和审查目录时按本节执行。迁包时按 9.3
同步更新引用和原生注册点。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、Quarkus 的架构定位与边界

Quarkus CDI 命令路由与上下文生命周期。Arc 管理 Bean 生命周期。框架通过 CDI 发现命令执行器与领域事件处理器，初始化与销毁由容器事件驱动。业务可提供替代
Bean。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主
API。运行时入口见 [Ddd4jQuarkusRuntime](src/main/java/io/ddd4j/quarkus/Ddd4jQuarkusRuntime.java)
，依赖与作用域见[模块 POM](pom.xml)。命令路由与投影算法复用 `ddd4j-core`，本模块负责容器适配及资源管理。

```mermaid
flowchart TB
    App["Quarkus 启动与关闭事件"] --> Entry["DddInitializer 与 CDI"]
    Entry --> Basic["命令路由和请求上下文"]
    Entry -.-> Projection["QuarkusCqrsProducer 与 Quartz"]
    Basic --> Core["ddd4j-core 契约与公共算法"]
    Projection --> Core
```

### CDI 解析与核心静态门面的两个启动入口

[DddContextInitializer.onStart](src/main/java/io/ddd4j/quarkus/context/DddContextInitializer.java) 收到 Quarkus
`StartupEvent` 后，分别检查发布器、主体、i18n
和命令总线是否能唯一解析。满足条件才将就绪贡献者和四个服务交给 [Ddd4jQuarkusRuntime.start](src/main/java/io/ddd4j/quarkus/Ddd4jQuarkusRuntime.java)
。未满足条件会记录原因并返回。遇到应用已启动但核心服务缺失，先检查 CDI 候选是否缺少或有歧义。

[DddInitializer.onStart](src/main/java/io/ddd4j/quarkus/DddInitializer.java) 是另一条具体路径，它保存原 provider 并将 CDI
的
i18n、主体接到核心门面，停止时处理恢复。业务翻译通过 [I18nKit](../../ddd4j-core/src/main/java/io/ddd4j/core/util/I18nKit.java)
读取当前 provider。修改 CDI 生命周期必须明白哪一个入口注册了哪一个对象，避免一次关闭误清另一个宿主的注册。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.quarkus](src/main/java/io/ddd4j/quarkus/)
。下表用于定位当前实现。新增代码的归属与保留路径见[第九节](#runtime-layout-standard)。

| 修改范围     | 源码入口                                                                                                                                                                                                                                                                                                                                                 | 先确认的行为                                                                       |
|--------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| 投影配置     | [QuarkusProjectionConfig](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/config/QuarkusProjectionConfig.java)                                                                                                                                      | 构建期选择和运行期装配使用同一组键。保留默认关闭、原 cron 默认值及引导任务校验时机 |
| 启动与上下文 | [DddInitializer](src/main/java/io/ddd4j/quarkus/DddInitializer.java)、[Ddd4jQuarkusRuntime](src/main/java/io/ddd4j/quarkus/Ddd4jQuarkusRuntime.java)、[DddContextInitializer](src/main/java/io/ddd4j/quarkus/context/DddContextInitializer.java)                                                                                                         | 观察容器事件，核实上下文注册和销毁回调                                             |
| Bean 与命令  | [DomainService](src/main/java/io/ddd4j/quarkus/annotation/ddd/DomainService.java)、[QuarkusCommandBus](src/main/java/io/ddd4j/quarkus/command/QuarkusCommandBus.java)                                                                                                                                                                                    | 检查实际发现、替代 Bean 与迟到执行器                                               |
| 投影选择     | [QuarkusCqrsProducer](src/main/java/io/ddd4j/quarkus/projection/QuarkusCqrsProducer.java)、[QuarkusJpaViewManager](src/main/java/io/ddd4j/quarkus/projection/QuarkusJpaViewManager.java)、[QuarkusProjectionViewManager](src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionViewManager.java)                                                    | 确认构建期模式、视图管理器和来源                                                   |
| Quartz 任务  | [QuarkusViewScheduler](src/main/java/io/ddd4j/quarkus/scheduler/QuarkusViewScheduler.java)、[QuartzViewScheduleHandle](src/main/java/io/ddd4j/quarkus/scheduler/QuartzViewScheduleHandle.java)、[RunnableHolder](src/main/java/io/ddd4j/quarkus/scheduler/RunnableHolder.java)、[RunnableJob](src/main/java/io/ddd4j/quarkus/scheduler/RunnableJob.java) | 跟踪回调注册、任务提交、取消与重试                                                 |

## 三、本模块的六项职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                    | 本模块源码                                                                                                  |
|--------------|------------------------------------------------------|-----------------------------------|-------------------------------------------------------------------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus` | [QuarkusCommandBus](src/main/java/io/ddd4j/quarkus/command/QuarkusCommandBus.java)                          |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`            | [CdiDomainEventPublisher](src/main/java/io/ddd4j/quarkus/event/CdiDomainEventPublisher.java)                |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                    | [QuarkusI18nProvider](src/main/java/io/ddd4j/quarkus/i18n/QuarkusI18nProvider.java)                         |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner` | [QuarkusProjectionViewManager](src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionViewManager.java) |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器       | [QuarkusViewScheduler](src/main/java/io/ddd4j/quarkus/scheduler/QuarkusViewScheduler.java)                  |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                 | [QuarkusSubjectProvider](src/main/java/io/ddd4j/quarkus/subject/QuarkusSubjectProvider.java)                |

通过 CDI 事件发布，核实观察者发现以及 `QuarkusEventHandlerRegistry` 的实际注册。

- `QuarkusI18nProvider` 按请求语言查询 `i18n/messages`，参数采用 printf 格式，缺少翻译时返回原键。
- `QuarkusSubjectProvider` 优先取得请求中的认证身份，再使用配置的后端。
- 投影管理器负责视图生命周期，调度器负责提交、取消和释放自有任务。从装配入口确认实际启用的任务和资源所有者。

## 四、Quarkus 的装配入口与生命周期

[DddInitializer](src/main/java/io/ddd4j/quarkus/DddInitializer.java) 观察 `StartupEvent` 和 `ShutdownEvent`，与
`Ddd4jQuarkusRuntime` 配合管理容器生命周期。CDI 负责 Bean 发现和注入，需保留业务替代 Bean、默认 Bean 唯一性及请求上下文恢复行为。

- ArC 通过 `annotation/ddd` 中的 CDI stereotype 发现服务。实体和值对象保持普通领域类型。`context` 管理上下文。
- [QuarkusCqrsProducer](src/main/java/io/ddd4j/quarkus/projection/QuarkusCqrsProducer.java) 参与投影服务与位置仓储装配。保留
  `ddd4j.quarkus.cqrs.projection.mode`，`durable` 使用持久投影，`legacy` 沿用原有 cron 和业务回调。
- `scheduler` 中的 `QuarkusNumericProjectionScheduler`、`QuarkusViewScheduler`、`QuartzViewScheduleHandle`、
  `RunnableHolder`、`RunnableJob` 分担数值周期、Quartz 任务与取消句柄的适配。不能仅按类名相似合并两条调度路径。

`DddInitializer` 重复启动后仍须恢复启动前的提供器。涉及请求上下文或销毁回调时，覆盖启用、异常退出和关闭路径。区分
`META-INF/beans.xml` 声明的发现模式与具体扩展是否被调用。

## 五、检查点仓储与投影装配

启用 `durable` 时，CDI 优先使用应用提供的持久 `ProjectionPositionRepository`，可由合适的 `EntityManager`
装配。排查时同时核实生效的模式和实际选中的仓储。

从 `ddd4j.quarkus.cqrs.projection.mode` 的构建期选择开始，区分 `legacy` 的 cron 回调和 `durable` 的持久投影。持久路径需核实
Quartz、JTA、位置仓储、事件来源和业务视图。默认内存路径不能证明重启可恢复。

相关实现见 [QuarkusCqrsProducer](src/main/java/io/ddd4j/quarkus/projection/QuarkusCqrsProducer.java)、[QuarkusJpaProjectionService](src/main/java/io/ddd4j/quarkus/projection/QuarkusJpaProjectionService.java)、[QuarkusJpaViewManager](src/main/java/io/ddd4j/quarkus/projection/QuarkusJpaViewManager.java)、[QuarkusProjectionRunner](src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionRunner.java)。

```mermaid
flowchart TB
    A["读取构建期 projection.mode"] --> B["选中 durable 路径并准备事件来源、位置仓储与视图"]
    B --> C["取得可用的 Quartz 调度器并登记回调"]
    C --> D["提交 Quartz 任务并保存句柄"]
    D --> E["触发视图处理，关闭时取消任务和回调"]
    D -->|失败或取消| F["提交失败时撤销回调，删除失败时保留重试所需句柄"]
```

`QuarkusViewScheduler` 需要可用且唯一的 Quartz 调度器。提交任务失败时清除已登记回调。取消任务时若 Quartz
删除失败，停止回调并保留句柄以便重试。原有 cron 回调与数值周期调度各走自己的入口。

核对检查点时区分单实例同一 `streamId` 的互斥、视图与位置的事务一致性、跨实例协调三件事。持久化保证取决于本次装配的仓储和提交路径。

## 六、就绪状态与原生健康检查

从 `Ddd4jQuarkusRuntime` 跟到 CDI
中的原生就绪检查，确认被选中的是预期注册表。请求上下文的激活与恢复需在真实容器中验证。本模块的原生适配见 [QuarkusReadinessHealthCheck](src/main/java/io/ddd4j/quarkus/health/QuarkusReadinessHealthCheck.java)。

健康检查应区分就绪与不可用，对外报告不泄露内部异常详情。启动失败或请求上下文恢复问题需结合实际 CDI 生命周期定位。

## 七、命令总线与容器语义

从 `QuarkusCommandBus` 检查 CDI 默认 Bean 与业务替代 Bean 的优先级。重复注册应在启动时失败，延迟发现的执行器仍能路由，退出后恢复调用前的请求上下文。

| 接入入口 | 总线实现                                                                           | 发现和分派方式                                                  |
|----------|------------------------------------------------------------------------------------|-----------------------------------------------------------------|
| Quarkus  | [QuarkusCommandBus](src/main/java/io/ddd4j/quarkus/command/QuarkusCommandBus.java) | 实现 `CommandBus`，组合内核，适配 CDI、替代 Bean 和缺失路由发现 |

[DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。

核实 `StartupEvent` 时的执行器快照和后续缺失路由发现。发现迟到的执行器后缓存路由。执行器异常按原样传播，业务失败结果由调用方取得，空命令与未注册命令分别处理。

## 八、目录归属、待治理事项与兼容边界

- 保留 `annotation/ddd` 的 CDI 组合注解和现有消费者。新增注解按标准归 `annotation`。`context` 负责请求作用域，`extension`
  负责容器扩展。
- 用 ArC 容器验证服务的 stereotype、作用域和领域实体的 Bean 发现边界。
- 保留数值周期和 Quartz 的调度、取消、关闭边界。持久化适配归 `repository/jpa`，不能将 JPA 仓储和事务逻辑复制到其他容器。

上述历史路径在明确迁移前保留。修改逻辑时不要顺带移动公开类型、重命名配置键或改变资源所有权。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

本节落实[上级目录标准](../AGENTS.md#runtime-layout-standard)
，适用于本模块新增类、包迁移与代码审查。生产根包为 [io.ddd4j.quarkus](src/main/java/io/ddd4j/quarkus/)，测试源码以
`src/test/java` 为根，目录与包名一致。

### 9.1 本模块目录树

```text
io.ddd4j.quarkus
├── annotation/     已有    组合注解和元注解适配
│   └── ddd/
├── command/        必备    命令总线与执行器接入
├── config/         已有    投影配置键、模式与引导任务校验
├── context/        已有    上下文、作用域和清理
├── event/          必备    领域事件发布与处理
├── health/         已有    原生就绪检查
├── i18n/           必备    国际化提供器与消息装配
├── projection/     必备    视图管理、投影服务和启停
├── repository/     已有    检查点仓储适配
│   └── jpa/
├── scheduler/      必备    任务提交、调度与取消
└── subject/        必备    主体提供器和身份接入
```

「必备」表示必须有真实实现或装配。「已有」记录本模块实际使用的专属目录，迁移要求见 9.3。根包公开入口包括 `DddInitializer`、
`Ddd4jQuarkusRuntime`。

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须包含有实际职责的实现或装配代码。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按必要的技术差异细分。不得恢复 `io.ddd4j.quarkus.cqrs` 或把旧
   `io.ddd4j.data` 包放回本模块。
3. **按职责放置可选实现。** 新增组合注解归 `annotation`，作用域归 `context`，容器扩展归 `extension`，原生检查归 `health`，JPA
   检查点归 `repository/jpa`。Quartz 的任务、回调及句柄归 `scheduler`。
4. **不以占位代码补目录。** 不创建空包、仅含包说明的职责目录、无实际行为的转发类或空接口。新增专属目录时说明现有职责包无法承接的具体原因。
5. **通用操作优先复用 `ddd4j-kit`。** 先确认本模块已有依赖和现成 API 的语义，保留依赖本框架的行为差异。
6. **公共契约与算法归 `ddd4j-core`。** 命令路由、回放和投影算法复用内核。本模块保留发现、调用、作用域及生命周期适配。
7. **存储与消息实现归对应能力模块。** 保留本模块必要的检查点适配，新增持久化逻辑先与 `ddd4j-data` 对照。消息交付算法优先归
   `ddd4j-mq`。
8. **保留原生装配方式。** 调整 `annotation/ddd`、CDI 类型或 Producer 时，核实发现配置、限定符、替代优先级、构建期属性和销毁回调。不得把原有
   cron 配置随包名更改。
9. **目录和行为契约持续检查。** 新增或移动实现时同步核对布局检查、对应的契约用例和 CI 入口。不得为通过检查删除断言或放宽原有门槛。

### 9.3 兼容路径与迁移约束

- 第八节列出的现有入口与历史子包在明确迁移前继续保留。目录规范自身不授权改变公开类名、配置键或构造参数。
- 移动类型时同步核对生产与测试源码、消费者 import、示例、扫描包、反射类名和 SPI
  资源。按[迁移说明](../../REFACTOR_MIGRATION.md)记录外部应用需更新的引用与重新编译要求。
- 审查变更前后线程、异常、资源所有权和关闭顺序。通过静态目录检查不能证明容器注册与运行时行为正确。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。默认与替代 Bean
两条入口均需验证。改动调度或持久投影时，区分基础接入、原有 cron 回调及持久投影，单独核对取消与关闭。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围     | 用例入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | 需要验证的行为                             |
|--------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------|
| CDI 生命周期 | [DddInitializerLifecycleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/DddInitializerLifecycleTest.java)、[QuarkusStereotypeDiscoveryTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/annotation/ddd/QuarkusStereotypeDiscoveryTest.java)、[Ddd4jQuarkusRuntimeTest](src/test/java/io/ddd4j/quarkus/Ddd4jQuarkusRuntimeTest.java)                                                                                                                                       | 启动、重复注册、销毁回调及原有提供器恢复   |
| 命令路由     | [QuarkusCommandBusOverrideTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/command/QuarkusCommandBusOverrideTest.java)、[QuarkusCommandBusTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/command/QuarkusCommandBusTest.java)                                                                                                                                                                                                                                            | 替代 Bean、重复注册、延迟发现与缓存        |
| 投影选择     | [QuarkusBasicRuntimeTest](src/test/java/io/ddd4j/quarkus/projection/QuarkusBasicRuntimeTest.java)、[QuarkusDisabledProjectionTest](src/test/java/io/ddd4j/quarkus/projection/QuarkusDisabledProjectionTest.java)、[QuarkusLegacyCronExecutionTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/scheduler/QuarkusLegacyCronExecutionTest.java)、[QuarkusCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/projection/QuarkusCqrsRuntimeContractTest.java) | 基础、禁用、历史 cron 与 CQRS 路径分别验证 |
| 任务所有权   | [QuartzProjectionOwnershipTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/scheduler/QuartzProjectionOwnershipTest.java)、[QuarkusRuntimeLifecycleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/projection/QuarkusRuntimeLifecycleTest.java)                                                                                                                                                                                                                           | 提交失败、取消重试及启停                   |
| 健康检查     | [QuarkusReadinessHealthCheckTest](src/test/java/io/ddd4j/quarkus/health/QuarkusReadinessHealthCheckTest.java)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | 就绪状态与对外报告                         |

### 10.2 目录与消费方检查

[布局脚本](../../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../../.github/workflows/verify.yml)
，检查本模块六项必备职责、已有仓储目录、部分类型归属、空目录、旧包残留与物理路径。第九节中的职责边界、容器发现和资源所有权还需结合源码与本模块用例判断。

调整公开依赖时核对[本模块独立消费 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/quarkus/new/pom.xml)
，避免聚合工程的测试类路径掩盖遗漏。

### 10.3 验证命令

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录迁移时使用
`python3 -m unittest scripts/test_runtime_package_layout.py`。代码变更先选取上表对应的用例，以下保留常用定向回归与整模块验证命令。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-quarkus -am -Dtest=QuarkusCommandBusOverrideTest,QuarkusCommandBusTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-quarkus -am verify
```
