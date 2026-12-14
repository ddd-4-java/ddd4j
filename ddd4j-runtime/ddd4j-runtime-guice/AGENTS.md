# ddd4j-runtime-guice

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 新增实现、移动包和审查目录时按本节执行。迁包时按 9.3
同步更新引用和原生注册点。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、Guice / Javalin 的架构定位与边界

Guice 绑定、可选能力与 Javalin 运行时接线。Guice 管理依赖注入，Javalin 负责 HTTP。两种接入共用本模块。保持基础装配可在裁掉可选组件的
JVM 中独立启动，Javalin Web 依赖由使用方显式引入。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主
API。绑定入口见 [GuiceDddModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceDddModule.java)
，依赖与作用域见[模块 POM](pom.xml)。命令路由与投影算法复用 `ddd4j-core`，本模块负责容器适配及资源管理。

```mermaid
flowchart TB
    App["Guice 应用或 Javalin"] --> Entry["Injector 与 Guice Module"]
    Entry --> Basic["命令绑定与核心 SPI"]
    Entry -.-> Projection["显式投影模块或 Javalin 工厂"]
    Basic --> Core["ddd4j-core 契约与公共算法"]
    Projection --> Core
```

### Injector 的绑定何时成为可分派的命令

[GuiceCommandModule.commandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCommandModule.java)
遍历 `Injector.getAllBindings()`，筛出具体执行器，从对应 Key
取得实例，再构造 [GuiceCommandBus](src/main/java/io/ddd4j/guice/command/GuiceCommandBus.java)
。因此宿主声明的绑定方式会影响发现结果。只实现了执行器接口、却从未纳入当前 Injector 的类，不会凭类路径自动进入这次扫描。

[GuiceDddModule.basic](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceDddModule.java)
安装核心模块、EventBus
和命令模块。完整入口另有投影等绑定。[GuiceCoreModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCoreModule.java)
定义基础绑定，[Ddd4jGuiceRuntime.start](src/main/java/io/ddd4j/guice/Ddd4jGuiceRuntime.java) 将已组装服务注册到核心。新增可选后端时从负责该能力的
Guice Module 接入。新命令的业务检查归执行器。这样一次 Injector 的创建、注册与关闭可以完整追踪，不依赖其他框架的启动事件。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.guice](src/main/java/io/ddd4j/guice/)
。下表用于定位当前实现。新增代码的归属与保留路径见[第九节](#runtime-layout-standard)。

| 修改范围       | 源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       | 先确认的行为                                                                                             |
|----------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------|
| 基础绑定       | [GuiceCoreModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCoreModule.java)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | `basic()` 与完整入口各安装一次。共享运行时、事件发布器、主体和国际化绑定，命令发现及可选依赖仍由入口选择 |
| 基础与完整绑定 | [GuiceDddModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceDddModule.java)、[Ddd4jGuiceRuntime](src/main/java/io/ddd4j/guice/Ddd4jGuiceRuntime.java)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | 先确认使用 basic() 还是完整模块，再查绑定与清理                                                          |
| 命令入口       | [GuiceCommandModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCommandModule.java)、[GuiceCommandBus](src/main/java/io/ddd4j/guice/command/GuiceCommandBus.java)、[JavalinCommandBus](src/main/java/io/ddd4j/guice/command/javalin/JavalinCommandBus.java)                                                                                                                                                                                                                                                                                                                                                                                                                                  | 分别定位注入入口与显式创建入口                                                                           |
| 显式投影       | [GuiceProjectionModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceProjectionModule.java)、[GuiceJdbcProjectionModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceJdbcProjectionModule.java)                                                                                                                                                                                                                                                                                                                                                                               | 检查读取器、仓储和启动绑定                                                                               |
| Javalin 视图   | [JavalinProjectionViewManager](src/main/java/io/ddd4j/guice/projection/javalin/JavalinProjectionViewManager.java)、[JavalinProjectionScheduler](src/main/java/io/ddd4j/guice/scheduler/javalin/JavalinProjectionScheduler.java)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | 核对显式调度器、视图集合与资源所有权                                                                     |
| 可选能力       | [GuiceCacheModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCacheModule.java)、[GuiceCryptoModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCryptoModule.java)、[GuiceLogsModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceLogsModule.java)、[GuiceMybatisModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceMybatisModule.java) | 检查基础模块是否意外加载未选中的类型                                                                     |

## 三、本模块的六项职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                    | 本模块源码                                                                                                                                                                                           |
|--------------|------------------------------------------------------|-----------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus` | [GuiceCommandBus](src/main/java/io/ddd4j/guice/command/GuiceCommandBus.java)、[JavalinCommandBus](src/main/java/io/ddd4j/guice/command/javalin/JavalinCommandBus.java)                               |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`            | [GuiceDomainEventPublisher](src/main/java/io/ddd4j/guice/event/GuiceDomainEventPublisher.java)                                                                                                       |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                    | [GuiceI18nProvider](src/main/java/io/ddd4j/guice/i18n/GuiceI18nProvider.java)                                                                                                                        |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner` | [GuiceViewManager](src/main/java/io/ddd4j/guice/projection/GuiceViewManager.java)、[JavalinProjectionViewManager](src/main/java/io/ddd4j/guice/projection/javalin/JavalinProjectionViewManager.java) |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器       | [JavalinProjectionScheduler](src/main/java/io/ddd4j/guice/scheduler/javalin/JavalinProjectionScheduler.java)                                                                                         |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                 | [GuiceSubjectProvider](src/main/java/io/ddd4j/guice/subject/GuiceSubjectProvider.java)                                                                                                               |

通过 Guava EventBus 分发，保持发布器与处理器使用的总线实例一致。

- `GuiceI18nProvider` 按请求语言查询 `i18n/messages`，参数采用 printf 格式，缺少翻译时返回原键。
- `GuiceSubjectProvider` 优先取得请求中的认证身份，再使用配置的后端。
- 投影管理器负责视图生命周期，调度器负责提交、取消和释放自有任务。在完整 Guice 绑定中，这两个接口由同一个对象实现。

## 四、Guice / Javalin 的装配入口与生命周期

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

运行时对象见 [Ddd4jGuiceRuntime](src/main/java/io/ddd4j/guice/Ddd4jGuiceRuntime.java)
。核对初始化、资源持有和关闭时，沿该对象追到调用方，区分容器托管的资源和应用传入的资源。

`Ddd4jGuiceRuntime` 登记领域事件发布器、主体提供器、国际化提供器和命令总线。检查生命周期时同时追踪 Injector
创建、运行时启动、关闭已绑定资源和撤销 SPI 注册。不要在基础接入中为清理操作临时创建可选服务。

## 五、检查点仓储与投影装配

显式持久投影要求应用绑定 `ProjectionPositionRepository`，可使用本模块 JDBC Module 或应用提供的持久存储。完整模块的默认内存仓储适用于非持久场景。

先确认使用 `basic()`、完整模块还是显式投影模块。基础入口不隐式增加 ORM。完整绑定中的内存实现、显式提供的持久位置仓储及 JDBC
适配分别核实。Javalin 路径还要检查视图管理器与调度工厂的资源归属。

相关实现见 [GuiceProjectionModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceProjectionModule.java)、[GuiceJdbcProjectionModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceJdbcProjectionModule.java)、[GuiceJdbcProjectionPositionRepository](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/repository/GuiceJdbcProjectionPositionRepository.java)、[JavalinProjectionViewManager](src/main/java/io/ddd4j/guice/projection/javalin/JavalinProjectionViewManager.java)。

```mermaid
flowchart TB
    A["basic() 配合显式投影 Module"] --> B["要求绑定位置仓储与 EventChunkReader"]
    B --> C["构造 DefaultProjectionService 和 ProjectionRunner"]
    C --> D["创建 GuiceViewManager 并由 Startup 启动"]
    D --> E["按视图注册任务，停止时取消句柄"]
    B -->|依赖缺失| F["绑定缺失时装配失败，不能静默改用空读取器"]
```

`GuiceProjectionModule` 通过 `requireBinding(...)` 要求位置仓储和 `EventChunkReader<Object>`
。检查泛型键是否完全匹配。完整模块的默认内存绑定与显式持久投影分开判断，不要用内存用例证明重启恢复。

核对检查点时区分单实例同一 `streamId` 的互斥、视图与位置的事务一致性、跨实例协调三件事。持久化保证取决于本次装配的仓储和提交路径。

## 六、就绪注册表与应用接入

就绪状态跟随 `Ddd4jGuiceRuntime` 的注册与清理。检查 Injector 及应用关闭路径，不能假设创建 Injector 就启动了 HTTP 健康端点。

沿注入的贡献者集合与 `readiness()` 返回值排查。关闭后核实原服务注册恢复。

## 七、命令总线与容器语义

Guice 应用使用 `GuiceCommandModule` 注入 `CommandBus`。Javalin 应用直接调用
`io.ddd4j.guice.command.javalin.JavalinCommandBus.create(...)`。检查这两个公开入口，避免只改其中一个。

| 接入入口                | 总线实现            | 发现和分派方式                                           |
|-------------------------|---------------------|----------------------------------------------------------|
| Guice                   | `GuiceCommandBus`   | 继承 `DefaultCommandBus`，通过 `GuiceCommandModule` 绑定 |
| Javalin（Guice 模块内） | `JavalinCommandBus` | 继承 `DefaultCommandBus`，保留 `create(...)` 工厂        |

[DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。

Guice 从 Module 绑定取得执行器，Javalin 则使用显式工厂。两条路径分别检查重复注册、未知命令以及执行器异常的传播，避免只覆盖
Injector 内的命令总线。

## 八、目录归属、待治理事项与兼容边界

- 保留 `annotation/ddd` 中的 Guice 元注解。注入 Module、绑定及 Provider 统一归 `module`。
- `command/javalin`、`projection/javalin`、`scheduler/javalin` 分别保留 Javalin 的接入层次。不得只为填满 `scheduler`
  新增没有职责的 Guice 类。
- `GuiceViewManager` 的两种接口当前指向同一单例。变更前核实线程池所有权、取消与关闭语义。Cache、Crypto、Logs、MyBatis
  不得变为基础入口的强制依赖。

上述历史路径在明确迁移前保留。修改逻辑时不要顺带移动公开类型、重命名配置键或改变资源所有权。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

本节落实[上级目录标准](../AGENTS.md#runtime-layout-standard)
，适用于本模块新增类、包迁移与代码审查。生产根包为 [io.ddd4j.guice](src/main/java/io/ddd4j/guice/)，测试源码以
`src/test/java` 为根，目录与包名一致。

### 9.1 本模块目录树

```text
io.ddd4j.guice
├── annotation/     已有    组合注解和元注解适配
│   └── ddd/
├── aspect/         已有    切面与拦截器
├── command/        必备    命令总线与执行器接入
│   └── javalin/
├── context/        已有    上下文、作用域和清理
├── event/          必备    领域事件发布与处理
├── i18n/           必备    国际化提供器与消息装配
├── module/         已有    核心、命令、扫描、投影及可选能力的 Guice 绑定
├── projection/     必备    视图管理、投影服务和启停
│   └── javalin/
├── repository/     已有    检查点仓储适配
├── scheduler/      必备    任务提交、调度与取消
│   └── javalin/
└── subject/        必备    主体提供器和身份接入
```

「必备」表示必须有真实实现或装配。「已有」记录本模块实际使用的专属目录，迁移要求见 9.3。根包保留 `Ddd4jGuiceRuntime`，应用从
`io.ddd4j.guice.module` 导入 Guice Module。

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须包含有实际职责的实现或装配代码。
   `scheduler/javalin` 已提供实际调度实现。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按必要的技术差异细分。不得恢复 `io.ddd4j.guice.cqrs` 或把旧
   `io.ddd4j.data` 包放回本模块。
3. **按职责放置可选实现。** 注入模块统一归 `module`，职责模块使用 `Guice<职责>Module` 命名。属性加载器使用
   `GuicePropertyLoader`。类型改名时同步更新调用方、装配引用与 CI 路径。Javalin 实现分别归 `command/javalin`、
   `projection/javalin` 和 `scheduler/javalin`，不得平铺到根包。
4. **不以占位代码补目录。** 不创建空包、仅含包说明的职责目录、无实际行为的转发类或空接口。新增专属目录时说明现有职责包无法承接的具体原因。
5. **通用操作优先复用 `ddd4j-kit`。** 先确认本模块已有依赖和现成 API 的语义，保留依赖本框架的行为差异。
6. **公共契约与算法归 `ddd4j-core`。** 命令路由、回放和投影算法复用内核。本模块保留发现、调用、作用域及生命周期适配。
7. **存储与消息实现归对应能力模块。** 保留本模块必要的检查点适配，新增持久化逻辑先与 `ddd4j-data` 对照。消息交付算法优先归
   `ddd4j-mq`。
8. **保留原生装配方式。** 迁移 `annotation/ddd` 或公开 Module 时同步注解引用、Injector 安装点、provider 签名和 Javalin
   工厂。保留 `GuiceViewManager` 双接口单例语义及应用的关闭职责。
9. **目录和行为契约持续检查。** 新增或移动实现时同步核对布局检查、对应的契约用例和 CI 入口。不得为通过检查删除断言或放宽原有门槛。

### 9.3 兼容路径与迁移约束

- 第八节列出的现有入口与历史子包在明确迁移前继续保留。目录规范自身不授权改变公开类名、配置键或构造参数。
- 移动类型时同步核对生产与测试源码、消费者 import、示例、扫描包、反射类名和 SPI
  资源。按[迁移说明](../../REFACTOR_MIGRATION.md)记录外部应用需更新的引用与重新编译要求。
- 审查变更前后线程、异常、资源所有权和关闭顺序。通过静态目录检查不能证明容器注册与运行时行为正确。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。修改 Module 绑定或 provider
签名时，运行裁掉可选依赖的独立 JVM 用例。全量类路径创建 Injector 可能掩盖可选类型被过早加载的问题。Javalin 还要覆盖显式工厂。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围             | 用例入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  | 需要验证的行为                     |
|----------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------|
| 基础装配与可选类路径 | [GuiceRuntimeModuleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/GuiceRuntimeModuleTest.java)、[GuiceOptionalCapabilitiesTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/GuiceOptionalCapabilitiesTest.java)                                                                                                                              | 裁掉未选组件后独立 JVM 仍能启动    |
| 命令与 Javalin       | [GuiceCommandBusTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/command/GuiceCommandBusTest.java)、[GuiceJavalinIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/GuiceJavalinIntegrationTest.java)、[CqrsJavalinModuleIndependenceTest](src/test/java/io/ddd4j/guice/command/javalin/arch/CqrsJavalinModuleIndependenceTest.java) | 覆盖注入和显式工厂                 |
| 生命周期与调度       | [GuiceRuntimeContractTest](src/test/java/io/ddd4j/guice/GuiceRuntimeContractTest.java)、[GuiceViewManagerTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/projection/GuiceViewManagerTest.java)、[GuiceCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/projection/GuiceCqrsRuntimeContractTest.java)                      | 启停、取消句柄、重复调度与注册清理 |
| 位置存储             | [GuiceInMemoryProjectionPositionRepositoryTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/repository/GuiceInMemoryProjectionPositionRepositoryTest.java)、[GuiceJdbcProjectionPositionRepositoryTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/repository/GuiceJdbcProjectionPositionRepositoryTest.java)                                  | 分别验证内存和 JDBC 路径           |
| 上下文与拦截         | [GuiceContextTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/context/GuiceContextTest.java)、[AsyncCleanupInterceptorTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/aspect/AsyncCleanupInterceptorTest.java)                                                                                                                               | 请求覆盖、线程复用与异步清理       |

### 10.2 目录与消费方检查

[布局脚本](../../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../../.github/workflows/verify.yml)
，检查本模块六项必备职责、已有仓储目录、部分类型归属、空目录、旧包残留与物理路径。第九节中的职责边界、容器发现和资源所有权还需结合源码与本模块用例判断。

调整公开依赖时核对[本模块独立消费 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/javalin/new/pom.xml)
，避免聚合工程的测试类路径掩盖遗漏。使用 Javalin Web 时由消费方显式声明该依赖。

### 10.3 验证命令

下列入口和命令面向采用本指南布局的维护线。若在只同步了文档的 `master` 上核对，主模块仍以该分支的 `Ddd4jGuiceModule`
为准，定向命令的 `-Dtest` 应只指定 `Ddd4jGuiceModuleTest`，并在 Surefire 报告中确认该用例实际执行。

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录迁移时使用
`python3 -m unittest scripts/test_runtime_package_layout.py`。代码变更先选取上表对应的用例，以下保留常用定向回归与整模块验证命令。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-guice -am -Dtest=GuiceRuntimeModuleTest,GuiceOptionalCapabilitiesTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-guice -am verify
```
