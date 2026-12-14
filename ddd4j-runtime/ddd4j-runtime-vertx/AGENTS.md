# ddd4j-runtime-vertx

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 新增实现、移动包和审查目录时按本节执行。迁包时按 9.3
同步更新引用和原生注册点。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、Vert.x 的架构定位与边界

Vert.x EventBus 的本地分发、命令和投影生命周期。应用负责传入 Vert.x 实例和命令执行器。运行时提供显式工厂、本地 EventBus
分发和投影调度。调用方保留 Vert.x 实例的关闭责任。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主
API。显式运行时入口见 [Ddd4jVertxRuntime](src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java)
，依赖与作用域见[模块 POM](pom.xml)。命令路由与投影算法复用 `ddd4j-core`，本模块负责容器适配及资源管理。

```mermaid
flowchart TB
    App["调用方持有 Vert.x"] --> Entry["Ddd4jVertxRuntime.create"]
    Entry --> Basic["命令总线与本地 EventBus"]
    App -.-> Projection["createWithProjection 启用 timer 和 worker"]
    Basic --> Core["ddd4j-core 契约与公共算法"]
    Projection --> Core
```

### Vert.x 实例、投影调度器与工作线程各归谁

[Ddd4jVertxRuntime.create](src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java)
建立基础运行时。要让视图消费事件，沿 [Ddd4jVertxRuntime.createWithProjection](src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java)
显式提供检查点仓储、事件读取器和视图。[VertxProjectionFactory.owned](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionFactory.java)
用 Vert.x
创建管理器所需调度资源，[VertxProjectionFactory.borrowed](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionFactory.java)
接受宿主现有的调度器。关闭时应尊重这两种资源来源。

显式传给 [VertxCommandBus.create](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/command/VertxCommandBus.java)
的执行器决定命令映射，[VertxDomainEventPublisher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/event/VertxDomainEventPublisher.java)
将领域事件接到 EventBus。这条本地发布路径和从可恢复游标重读事件的投影路径有不同的输入。有在线订阅者并不说明重启后能补齐视图。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.vertx](src/main/java/io/ddd4j/vertx/)
。下表用于定位当前实现。新增代码的归属与保留路径见[第九节](#runtime-layout-standard)。

| 修改范围     | 源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                        | 先确认的行为                                                                                               |
|--------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------|
| 持久投影装配 | [VertxProjectionFactory](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionFactory.java)                                                                                                                                                                                                                               | `owned` 由管理器持有调度器，`borrowed` 借用应用调度器。保留对仓储与读取器的校验，由 Runtime 负责挂接及启停 |
| 运行时与命令 | [Ddd4jVertxRuntime](src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java)、[VertxCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/command/VertxCommandBus.java)                                                                                                                                                                      | 确认调用方提供的实例与执行器快照                                                                           |
| 本地事件     | [VertxDomainEventPublisher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/event/VertxDomainEventPublisher.java)、[LocalEventMessageCodec](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/event/LocalEventMessageCodec.java)                | 跟踪 EventBus 本地消息与 Codec 名称                                                                        |
| 请求服务     | [VertxI18nRegistration](src/main/java/io/ddd4j/vertx/i18n/VertxI18nRegistration.java)、[VertxSubjectProvider](src/main/java/io/ddd4j/vertx/subject/VertxSubjectProvider.java)                                                                                                                                                                                                                                                                   | 核实请求覆盖和关闭后的服务恢复                                                                             |
| 投影         | [VertxProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionViewManager.java)、[VertxProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/scheduler/VertxProjectionScheduler.java) | 定位 timer、worker、异步完成和取消                                                                         |

## 三、本模块的六项职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                                   | 本模块源码                                                                                                                                                                                                                |
|--------------|------------------------------------------------------|--------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus`                | [VertxCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/command/VertxCommandBus.java)                          |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`、`LocalEventMessageCodec` | [VertxDomainEventPublisher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/event/VertxDomainEventPublisher.java)        |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                                   | [VertxI18nProvider](src/main/java/io/ddd4j/vertx/i18n/VertxI18nProvider.java)                                                                                                                                             |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner`                | [VertxProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionViewManager.java) |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器                      | [VertxProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/scheduler/VertxProjectionScheduler.java)      |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                                | [VertxSubjectProvider](src/main/java/io/ddd4j/vertx/subject/VertxSubjectProvider.java)                                                                                                                                    |

通过本地 EventBus 和 `LocalEventMessageCodec` 传递事件。先区分本地交付与跨进程链路，本地交付不要求网络 Codec。

- `VertxI18nProvider` 按请求语言查询 `i18n/messages`，参数采用 printf 格式，缺少翻译时返回原键。
- `VertxSubjectProvider` 优先取得请求中的认证身份，再使用配置的后端。默认启动保留内存认证能力，应用提供的认证后端优先。
- 投影管理器负责视图生命周期，调度器负责提交、取消和释放自有任务。从装配入口确认实际启用的任务和资源所有者。

## 四、Vert.x 的装配入口与生命周期

[Ddd4jVertxRuntime](src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java) 通过 `create(...)` 和
`createWithProjection(...)` 显式接线。调用方传入 Vert.x、执行器以及可选投影所需的仓储、读取器和视图。没有独立 `config` 或
`health` 包，运行时通过 `readiness()` 暴露就绪状态。

`event` 通过 EventBus 做本地分发，包含 `LocalEventMessageCodec`。本地交付不要求网络编解码。投影由 timer 触发、worker 执行，失败交给
Vert.x 异常处理器。关闭调度器取消后续触发，传入的 Vert.x 实例仍由调用方关闭。

基础工厂只接收 Vert.x 与执行器集合。显式投影工厂可以使用运行时创建的调度适配，也可接收调用方提供的调度器。`start()`
先启动已配置的视图管理器，再登记核心 SPI 与主体。`close()` 关闭投影管理器并撤销注册，不能关闭调用方持有的 Vert.x。

## 五、检查点仓储与投影装配

启用持久投影时，应用通过 `createWithProjection(...)` 提供持久 `ProjectionPositionRepository`。同一仓储供受管视图的位点读取与提交使用。

`createWithProjection(...)` 用传入的仓储与读取器构造投影运行器。保留
`VertxProjectionScheduler.create(vertx, views, runner)` 对传入实例的使用。timer 触发后在 worker 执行投影，失败交给 Vert.x
异常处理器，关闭时取消后续触发。

相关实现见 [Ddd4jVertxRuntime](src/main/java/io/ddd4j/vertx/Ddd4jVertxRuntime.java)、[VertxProjectionViewManager](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/projection/VertxProjectionViewManager.java)、[VertxProjectionScheduler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/main/java/io/ddd4j/vertx/scheduler/VertxProjectionScheduler.java)。

```mermaid
flowchart TB
    A["createWithProjection 接收外部仓储、读取器与视图"] --> B["校验位置仓储与事件来源"]
    B --> C["组装 DefaultProjectionService 与 ProjectionRunner"]
    C --> D["timer 触发，worker 执行投影"]
    D --> E["异步完成后再检查视图结果与检查点"]
    D -->|失败或取消| F["失败交给异常处理器，停止时取消后续触发"]
```

持久入口拒绝 `InMemoryProjectionPositionRepository` 和 `NoopEventChunkReader`。没有启用投影时，`triggerProjections()`
返回失败的 Future。调用方应观察 Future 完成状态，不能把方法返回当作本批次已经完成。

核对检查点时区分单实例同一 `streamId` 的互斥、视图与位置的事务一致性、跨实例协调三件事。持久化保证取决于本次装配的仓储和提交路径。

## 六、就绪注册表与应用接入

就绪状态由 `Ddd4jVertxRuntime.readiness()` 返回。若要对接 HTTP 检查，先检查调用方和 `ddd4j-web-vertx` 的接入点，不能让基础工厂为此创建第二个
Vert.x 实例。

基础工厂的默认提供器应在关闭后恢复。排查就绪状态时同时确认运行时已启动、读取的是同一注册表，以及应用层是否实际发布检查。

## 七、命令总线与容器语义

显式工厂接收执行器并建立命令路由。命令分派与 EventBus 事件交付是不同入口，不能把本地事件回调是否执行当成命令注册的证据。

| 接入入口 | 总线实现          | 发现和分派方式                                 |
|----------|-------------------|------------------------------------------------|
| Vert.x   | `VertxCommandBus` | 继承 `DefaultCommandBus`，由显式入口提供执行器 |

[DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。

`VertxCommandBus.create(...)` 捕获执行器集合的快照。装配期冲突应从工厂传播，重复传入同一执行器也要拒绝。不同命令类型的执行器即使比较相等，也不能因为集合去重丢失路由。

## 八、目录归属、待治理事项与兼容边界

- 保留 `create(...)` 与 `createWithProjection(...)` 两种公开接入。六个核心目录足以表达当前能力，不补 `config`、`repository`
  或 `health` 空壳。
- `event` 承担发布和本地消息编解码，`scheduler` 承担 timer 和 worker 的调度，`projection` 承担视图管理。避免在事件循环中执行阻塞式投影。
- 关闭视图和调度任务时不接管调用方的 Vert.x 生命周期。保留取消后续触发和异步失败传播路径。

上述历史路径在明确迁移前保留。修改逻辑时不要顺带移动公开类型、重命名配置键或改变资源所有权。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

本节落实[上级目录标准](../AGENTS.md#runtime-layout-standard)
，适用于本模块新增类、包迁移与代码审查。生产根包为 [io.ddd4j.vertx](src/main/java/io/ddd4j/vertx/)，测试源码以
`src/test/java` 为根，目录与包名一致。

### 9.1 本模块目录树

```text
io.ddd4j.vertx
├── command/        必备    命令总线与执行器接入
├── event/          必备    领域事件发布与处理
├── i18n/           必备    国际化提供器与消息装配
├── projection/     必备    视图管理、投影服务和启停
├── scheduler/      必备    任务提交、调度与取消
└── subject/        必备    主体提供器和身份接入
```

「必备」表示必须有真实实现或装配。「已有」记录本模块实际使用的专属目录，迁移要求见 9.3。根包公开入口包括 `Ddd4jVertxRuntime`。

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须包含有实际职责的实现或装配代码。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按必要的技术差异细分。不得恢复 `io.ddd4j.vertx.cqrs` 或把旧
   `io.ddd4j.data` 包放回本模块。
3. **按职责放置可选实现。** 本地消息与 Codec 归 `event`，视图生命周期归 `projection`，timer、worker 和取消句柄归 `scheduler`
   。位置仓储从调用方接收，不新增占位 `repository`。
4. **不以占位代码补目录。** 不创建空包、仅含包说明的职责目录、无实际行为的转发类或空接口。新增专属目录时说明现有职责包无法承接的具体原因。
5. **通用操作优先复用 `ddd4j-kit`。** 先确认本模块已有依赖和现成 API 的语义，保留依赖本框架的行为差异。
6. **公共契约与算法归 `ddd4j-core`。** 命令路由、回放和投影算法复用内核。本模块保留发现、调用、作用域及生命周期适配。
7. **存储与消息实现归对应能力模块。** 从应用接收位置仓储与事件读取器，持久化实现优先归 `ddd4j-data`。消息交付算法优先归
   `ddd4j-mq`。
8. **保留原生装配方式。** 保留 `create(...)`、`createWithProjection(...)`、`triggerProjections()` 及调度工厂签名。移动 Codec
   或工厂前核实注册名、调用线程、异常交付和实例所有权。
9. **目录和行为契约持续检查。** 新增或移动实现时同步核对布局检查、对应的契约用例和 CI 入口。不得为通过检查删除断言或放宽原有门槛。

### 9.3 兼容路径与迁移约束

- 第八节列出的现有入口与历史子包在明确迁移前继续保留。目录规范自身不授权改变公开类名、配置键或构造参数。
- 移动类型时同步核对生产与测试源码、消费者 import、示例、扫描包、反射类名和 SPI
  资源。按[迁移说明](../../REFACTOR_MIGRATION.md)记录外部应用需更新的引用与重新编译要求。
- 审查变更前后线程、异常、资源所有权和关闭顺序。通过静态目录检查不能证明容器注册与运行时行为正确。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。变更 timer、worker
或事件交付后，等待异步处理完成再判断投影与关闭结果。分别核实后续触发已取消、调用方传入的实例仍可由应用管理。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围   | 用例入口                                                                                                                                                                                                                      | 需要验证的行为                           |
|------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------|
| 基础工厂   | [Ddd4jVertxRuntimeTest](src/test/java/io/ddd4j/vertx/Ddd4jVertxRuntimeTest.java)                                                                                                                                              | 默认提供器登记、关闭及原状态恢复         |
| 命令快照   | [VertxCommandBusTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/test/java/io/ddd4j/vertx/command/VertxCommandBusTest.java)                      | 同步路由、重复实例、相等执行器与未知命令 |
| 本地事件   | [VertxDomainEventPublisherTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/test/java/io/ddd4j/vertx/event/VertxDomainEventPublisherTest.java)    | 无需网络 Codec 的本地交付                |
| 投影与资源 | [VertxCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/test/java/io/ddd4j/vertx/projection/VertxCqrsRuntimeContractTest.java) | 异步完成、取消、停止和重启后的行为       |

### 10.2 目录与消费方检查

[布局脚本](../../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../../.github/workflows/verify.yml)
，检查本模块六项必备职责、部分类型归属、空目录、旧包残留与物理路径。第九节中的职责边界、容器发现和资源所有权还需结合源码与本模块用例判断。

调整公开依赖时核对[本模块独立消费 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/vertx/new/pom.xml)
，避免聚合工程的测试类路径掩盖遗漏。

### 10.3 验证命令

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录迁移时使用
`python3 -m unittest scripts/test_runtime_package_layout.py`。代码变更先选取上表对应的用例，以下保留常用定向回归与整模块验证命令。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-vertx -am -Dtest=VertxDomainEventPublisherTest,VertxCqrsRuntimeContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-vertx -am verify
```
