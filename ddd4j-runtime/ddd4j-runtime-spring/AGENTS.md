# ddd4j-runtime-spring

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 新增实现、移动包和审查目录时按本节执行。迁包时按 9.3
同步更新引用和原生注册点。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、Spring 的架构定位与边界

Spring Bean 发现、命令事务与投影调度。Spring MVC 与 WebFlux 共用这个运行时。Spring Framework 的 SPI 实现和配置留在本模块，Spring
Boot 自动装配由外部 starter 承担，见[模块边界说明](README.md)。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主
API。配置入口见 [SpringCoreConfig](src/main/java/io/ddd4j/spring/config/SpringCoreConfig.java)
，依赖与作用域见[模块 POM](pom.xml)。命令路由与投影算法复用 `ddd4j-core`，本模块负责容器适配及资源管理。

```mermaid
flowchart TB
    App["Spring 应用上下文"] --> Entry["SpringCoreConfig 与 SpringCommandConfig"]
    Entry --> Basic["单例初始化和事务代理"]
    Entry -.-> Projection["SpringProjectionConfig 与 TaskScheduler"]
    Basic --> Core["ddd4j-core 契约与公共算法"]
    Projection --> Core
```

### 命令执行器在容器的哪个时刻可见

[SpringCommandConfig](src/main/java/io/ddd4j/spring/config/SpringCommandConfig.java)
为没有自定义总线的应用提供默认接入。在容器发现模式下，[SpringCommandBus.afterSingletonsInstantiated](src/main/java/io/ddd4j/spring/command/SpringCommandBus.java)
等待单例就绪，再从 `ApplicationContext` 取得 `CommandExecutor` Bean 并建立命令映射。消费者拿到的是 Spring
管理的执行器，因此声明在执行器上的事务或其他代理行为也需要经这个 Bean 调用。

命令匹配异常应从发现的 Bean
与命令类型检查。投影视图的启动、调度与关闭沿 [SpringProjectionConfig](src/main/java/io/ddd4j/spring/config/SpringProjectionConfig.java)
独立装配。两个功能共享 Spring 容器，一个命令能分派并不能说明另一个投影已有事件源和持久检查点。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.spring](src/main/java/io/ddd4j/spring/)
。下表用于定位当前实现。新增代码的归属与保留路径见[第九节](#runtime-layout-standard)。

| 修改范围       | 源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | 先确认的行为                                                                                           |
|----------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| 缺省 Bean 条件 | [MissingBeanCondition](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/config/MissingBeanCondition.java)                                                                                                                                                                                                                                                                                                                                                                                                                                     | 命令总线、投影调度器和管理器共用注册阶段判断。保留各自的 `@Conditional` 类型，不提前初始化 FactoryBean |
| 基础配置       | [SpringCoreConfig](src/main/java/io/ddd4j/spring/config/SpringCoreConfig.java)、[SpringCommandConfig](src/main/java/io/ddd4j/spring/config/SpringCommandConfig.java)、[SpringProjectionConfig](src/main/java/io/ddd4j/spring/config/SpringProjectionConfig.java)                                                                                                                                                                                                                                                                                                                                                                                | 基础 SPI、单例完成后的命令发现、投影调度分开装配                                                       |
| 上下文和注解   | [SpringContextBridge](src/main/java/io/ddd4j/spring/context/SpringContextBridge.java)、[AnnotationFusionVerifier](src/main/java/io/ddd4j/spring/annotation/AnnotationFusionVerifier.java)                                                                                                                                                                                                                                                                                                                                                                                                                                                       | 检查上下文桥接、组合注解和扫描范围                                                                     |
| 投影位置       | [JpaProjectionPositionRepository](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/repository/jpa/JpaProjectionPositionRepository.java)、[SpringJpaProjectionPositionRepository](src/main/java/io/ddd4j/spring/repository/legacy/SpringJpaProjectionPositionRepository.java)                                                                                                                                                                                                                                                                  | 先确定实际实体与 Spring Data 仓储，再检查位置转换                                                      |
| 事件交付       | [SpringMQDeliveryConfig](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/delivery/SpringMQDeliveryConfig.java)、[SpringMQInboxStore](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/delivery/SpringMQInboxStore.java)、[SpringOutboxDispatcher](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/delivery/SpringOutboxDispatcher.java) | 区分消息装配、去重记录与待发送事件的调度                                                               |

## 三、本模块的六项职责与行为契约

| 必备目录     | 负责的行为                                           | 主要契约或实现                    | 本模块源码                                                                                               |
|--------------|------------------------------------------------------|-----------------------------------|----------------------------------------------------------------------------------------------------------|
| `command`    | 发现和注册命令执行器、适配容器调用入口，复用公共路由 | `CommandBus`、`DefaultCommandBus` | [SpringCommandBus](src/main/java/io/ddd4j/spring/command/SpringCommandBus.java)                          |
| `event`      | 发布领域事件，按需注册处理器、适配本地消息编解码     | `DomainEventPublisher`            | [SpringDomainEventPublisher](src/main/java/io/ddd4j/spring/event/SpringDomainEventPublisher.java)        |
| `i18n`       | 解析语言和消息，装配框架消息源                       | `I18nProvider`                    | [SpringI18nProvider](src/main/java/io/ddd4j/spring/i18n/SpringI18nProvider.java)                         |
| `projection` | 装配投影运行器，管理视图及其启停                     | `ViewManager`、`ProjectionRunner` | [SpringProjectionViewManager](src/main/java/io/ddd4j/spring/projection/SpringProjectionViewManager.java) |
| `scheduler`  | 创建、执行、取消调度任务，释放自有调度资源           | `ViewScheduler`、框架调度器       | [SpringProjectionScheduler](src/main/java/io/ddd4j/spring/scheduler/SpringProjectionScheduler.java)      |
| `subject`    | 取得请求身份并接入配置的认证后端                     | `SubjectProvider`                 | [SpringSubjectProvider](src/main/java/io/ddd4j/spring/subject/SpringSubjectProvider.java)                |

通过 Spring 的 ApplicationEventPublisher 发布领域事件，分别核实发布器和处理器注册。

- `SpringI18nProvider` 按请求语言查询 `i18n/messages`，参数采用 printf 格式，缺少翻译时返回原键。同时保留容器消息源的接入。
- `SpringSubjectProvider` 优先取得请求中的认证身份，再使用配置的后端。
- 投影管理器负责视图生命周期，调度器负责提交、取消和释放自有任务。从装配入口确认实际启用的任务和资源所有者。

## 四、Spring 的装配入口与生命周期

通过 `@Configuration`、`@Bean`、`@Import` 和 AOP 分开装配各项能力。根包没有单一的 `Ddd4jSpringRuntime` 入口。

- [SpringCoreConfig](src/main/java/io/ddd4j/spring/config/SpringCoreConfig.java)
  装配基础服务和就绪状态注册表。[SpringCommandConfig](src/main/java/io/ddd4j/spring/config/SpringCommandConfig.java)
  启用命令发现。保留 `@Import(SpringCommandConfig.class)` 和显式传入 `ApplicationContext`、`CommandRegistry` 的接入方式。
- [SpringProjectionConfig](src/main/java/io/ddd4j/spring/config/SpringProjectionConfig.java) 适配 `TaskScheduler`，将调度器、
  `ProjectionRunner` 和业务视图交给 `SpringProjectionViewManager`。
- `annotation`、`aspect`、`config`、`context`、`properties` 承担组合注解、切面、配置、上下文和属性绑定。`repository/jpa` 与
  `repository/legacy` 保留各自的实体与扫描边界。
- `delivery` 有 MQ、集成事件写入、Inbox 和 Outbox 装配。`util` 保留 `BeanKit`、`ClassKit`、`I18nKit`、`SignKit`。这些历史职责按第八节评估。

命令事务与投影提交通过不同入口建立。改动执行器注册时经真实 Spring 代理调用命令，改动视图写入时沿 `ProjectionRunner`
检查具体的提交器与事务管理器。仅创建 `ApplicationContext` 不能说明两个入口都已生效。

## 五、检查点仓储与投影装配

启用持久投影时，运行器必须由持久的 `ProjectionPositionRepository` 装配。应用可以使用本模块的 JPA 适配，也可以提供符合事务和恢复要求的外部实现。

显式入口接收已装配的 `ProjectionRunner`，另有两条 Spring Data JPA
位置存储路径。先核对实体扫描范围和实际选中的仓储，再检查首次位置对象转换、保存、重启续读。不得把两个实体包一起扩大扫描。

相关实现见 [SpringProjectionConfig](src/main/java/io/ddd4j/spring/config/SpringProjectionConfig.java)、[JpaProjectionPositionRepository](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/repository/jpa/JpaProjectionPositionRepository.java)、[SpringJpaProjectionPositionRepository](src/main/java/io/ddd4j/spring/repository/legacy/SpringJpaProjectionPositionRepository.java)、[SpringProjectionCommitter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/projection/SpringProjectionCommitter.java)。

```mermaid
flowchart TB
    A["SpringProjectionConfig 取得 TaskScheduler、运行器和视图"] --> B["SpringProjectionScheduler 触发视图管理器"]
    B --> C["ProjectionRunner 读取待处理批次"]
    C --> D["配置 SpringProjectionCommitter 时检查预期位置"]
    D --> E["视图写入与检查点在同一事务提交"]
    D -->|跳过或失败| F["位置已推进则跳过，视图失败则回滚"]
```

`SpringProjectionCommitter.commit(...)` 通过 `TransactionTemplate` 进入事务，以共享的 EntityManager 委托 JPA
条件提交。仅在实际使用该提交器的路径上验证原子性。位置已由其他执行者推进时跳过本次视图工作，视图失败时检查位置和视图写入一同回滚。

核对检查点时区分单实例同一 `streamId` 的互斥、视图与位置的事务一致性、跨实例协调三件事。持久化保证取决于本次装配的仓储和提交路径。

## 六、就绪注册表与应用接入

检查 `SpringCoreConfig` 从容器取得的 `ReadinessContributor` 及构造出的注册表。需要对接应用健康端点时，先核实已有 Spring
Boot 桥接，避免为核心装配硬性引入 Actuator。

`readinessContributors.orderedStream()` 决定贡献者的注册顺序。新增贡献者要核对 Spring 排序后的结果，避免用未排序集合替代。

## 七、命令总线与容器语义

显式启用使用 `@Import(SpringCommandConfig.class)`。传入 `CommandRegistry` 的应用通过
`io.ddd4j.spring.command.SpringCommandBus` 的双参数构造器装配。区分命令执行器发现失败与事务回滚，验证提交或回滚时必须经
Spring 代理调用。

| 接入入口 | 总线实现                                                                        | 发现和分派方式                                                                                          |
|----------|---------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| Spring   | [SpringCommandBus](src/main/java/io/ddd4j/spring/command/SpringCommandBus.java) | 实现 `CommandBus` 和 `SmartInitializingSingleton`，单例初始化完成后发现执行器，委托内核并由事务代理包装 |

[DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
按命令的精确运行时类型路由。重复注册在装配阶段失败，未注册且无法发现的命令在执行时失败。

**事务契约**　正常返回时提交，包括业务失败的 `R`。抛出运行时异常时按 Spring 默认规则回滚。不能在整理包名时改变传播方式、执行线程或异常语义。

两种入口分别覆盖容器发现与显式 `CommandRegistry`。两者都要在代理外部观察数据库提交与回滚结果。不能通过 `new`
出来的裸对象或类内自调用推断代理事务生效。

## 八、目录归属、待治理事项与兼容边界

- 组合注解保留 Spring 元注解和别名。新建跨能力配置归 `config`，属性归 `properties`，无需补建 `Ddd4jSpringRuntime`。
- `delivery` 仅保留必要的 Spring 接线。调整 Inbox、Outbox 或集成事件之前，先比对 `ddd4j-mq` 的交付算法与事务参与方式。
- `util` 内通用操作先查 `ddd4j-kit`。与 Spring 消息源、Bean 解析相关的行为须核实语义后才能复用。保留 `repository/jpa`、
  `repository/legacy` 各自扫描范围和消费者。

上述历史路径在明确迁移前保留。修改逻辑时不要顺带移动公开类型、重命名配置键或改变资源所有权。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

本节落实[上级目录标准](../AGENTS.md#runtime-layout-standard)
，适用于本模块新增类、包迁移与代码审查。生产根包为 [io.ddd4j.spring](src/main/java/io/ddd4j/spring/)，测试源码以
`src/test/java` 为根，目录与包名一致。

### 9.1 本模块目录树

```text
io.ddd4j.spring
├── annotation/     已有    组合注解和元注解适配
├── aspect/         已有    切面与拦截器
├── command/        必备    命令总线与执行器接入
├── config/         已有    容器配置及装配
├── context/        已有    上下文、作用域和清理
├── delivery/       已有    已有的消息交付装配
├── event/          必备    领域事件发布与处理
├── i18n/           必备    国际化提供器与消息装配
├── projection/     必备    视图管理、投影服务和启停
├── properties/     已有    配置属性与参数绑定
├── repository/     已有    检查点仓储适配
│   ├── jpa/
│   └── legacy/
├── scheduler/      必备    任务提交、调度与取消
├── subject/        必备    主体提供器和身份接入
└── util/           已有    保留现有工具的兼容行为
```

「必备」表示必须有真实实现或装配。「已有」记录本模块实际使用的专属目录，迁移要求见 9.3。配置入口位于 `config`，无需另建运行时空壳。

### 9.2 九条执行规则

1. **六个核心目录必须齐全。** `command`、`event`、`i18n`、`projection`、`scheduler`、`subject` 均须包含有实际职责的实现或装配代码。
2. **同一职责使用相同名称和层级。** 先按职责归类，再按必要的技术差异细分。不得恢复 `io.ddd4j.spring.cqrs` 或把旧
   `io.ddd4j.data` 包放回本模块。
3. **按职责放置可选实现。** 框架级配置归 `config`，属性绑定归 `properties`，组合注解、切面与上下文分别归 `annotation`、
   `aspect`、`context`。保留已有 `delivery` 和 `util` 的兼容入口。
4. **不以占位代码补目录。** 不创建空包、仅含包说明的职责目录、无实际行为的转发类或空接口。新增专属目录时说明现有职责包无法承接的具体原因。
5. **通用操作优先复用 `ddd4j-kit`。** 先确认本模块已有依赖和现成 API 的语义，保留依赖本框架的行为差异。
6. **公共契约与算法归 `ddd4j-core`。** 命令路由、回放和投影算法复用内核。本模块保留发现、调用、作用域及生命周期适配。
7. **存储与消息实现归对应能力模块。** 保留本模块必要的检查点适配，新增持久化逻辑先与 `ddd4j-data` 对照。消息交付算法优先归
   `ddd4j-mq`。
8. **保留原生装配方式。** 移动 Bean、组合注解或 JPA 类型时，核实 `@Import`、组件扫描、实体扫描及 Spring Data
   仓储扫描。保持注解别名、事务代理、配置键和两条命令入口。
9. **目录和行为契约持续检查。** 新增或移动实现时同步核对布局检查、对应的契约用例和 CI 入口。不得为通过检查删除断言或放宽原有门槛。

### 9.3 兼容路径与迁移约束

- 第八节列出的现有入口与历史子包在明确迁移前继续保留。目录规范自身不授权改变公开类名、配置键或构造参数。
- 移动类型时同步核对生产与测试源码、消费者 import、示例、扫描包、反射类名和 SPI
  资源。按[迁移说明](../../REFACTOR_MIGRATION.md)记录外部应用需更新的引用与重新编译要求。
- 审查变更前后线程、异常、资源所有权和关闭顺序。通过静态目录检查不能证明容器注册与运行时行为正确。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。命令注册和投影调度有独立生命周期，分别走对应入口。事务覆盖正常结果、业务失败结果和运行时异常。位置仓储变更另查首次落库和重启续读。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围       | 用例入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | 需要验证的行为                                 |
|----------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------|
| 命令与事务     | [SpringCommandBusTest](src/test/java/io/ddd4j/spring/command/SpringCommandBusTest.java)、[SpringCommandTransactionTest](src/test/java/io/ddd4j/spring/command/SpringCommandTransactionTest.java)                                                                                                                                                                                                                                                                                                                                                                                | 发现和显式注册均覆盖成功、业务失败返回及抛异常 |
| 检查点与事务   | [SpringProjectionCommitterIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/projection/SpringProjectionCommitterIntegrationTest.java)、[SpringJpaProjectionPositionDatabaseTest](src/test/java/io/ddd4j/spring/repository/legacy/SpringJpaProjectionPositionDatabaseTest.java)                                                                                                                                                                                | 已推进时跳过、失败回滚、首次落库和重启续读     |
| 容器与核心 SPI | [SpringRuntimeContractTest](src/test/java/io/ddd4j/spring/context/SpringRuntimeContractTest.java)、[SpringCoreConfigReadinessContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/config/SpringCoreConfigReadinessContractTest.java)、[SpringI18nProviderContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/i18n/SpringI18nProviderContractTest.java) | 上下文恢复、贡献者顺序及消息源                 |
| 投影与可选依赖 | [SpringCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/projection/SpringCqrsRuntimeContractTest.java)、[SpringOptionalClasspathTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/projection/SpringOptionalClasspathTest.java)                                                                                                                | 视图启停及可选类路径                           |
| 消息交付       | [SpringMQDeliveryIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/delivery/SpringMQDeliveryIntegrationTest.java)、[SpringMQInboxStoreIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/delivery/SpringMQInboxStoreIntegrationTest.java)                                                                                                    | 按变更范围检查交付和去重记录                   |

### 10.2 目录与消费方检查

[布局脚本](../../scripts/test_runtime_package_layout.py) 已接入 [verify 工作流](../../.github/workflows/verify.yml)
，检查本模块六项必备职责、已有仓储目录、部分类型归属、空目录、旧包残留与物理路径。第九节中的职责边界、容器发现和资源所有权还需结合源码与本模块用例判断。

调整公开依赖时核对[本模块独立消费 POM](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/spring/new/pom.xml)
，避免聚合工程的测试类路径掩盖遗漏。

### 10.3 验证命令

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。目录迁移时使用
`python3 -m unittest scripts/test_runtime_package_layout.py`。代码变更先选取上表对应的用例，以下保留常用定向回归与整模块验证命令。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-spring -am -Dtest=SpringCommandTransactionTest,SpringCommandBusTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-spring -am verify
```
