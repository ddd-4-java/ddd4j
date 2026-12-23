# DDD4J 根工程协作指南

DDD4J 让同一个 Java 领域模型在不同框架下执行。以订单支付为例，Javalin 和 Spring 可以采用不同的 HTTP
入口、认证引擎和事务机制，订单是否可以确认、重复确认返回什么，仍由同一个订单聚合决定。框架提供表达和执行业务的契约，应用拥有业务规则，适配器负责把契约落实到实际容器、数据库和消息系统。更换宿主时，应当能指出哪一段需要重新装配，以及哪段领域代码可以原样使用。

本指南适用于三条维护线，示例以 `feature/2.0.x`（JDK 17、Spring 6）为准。首次引入工件看 [README](README.md)。判断某项能力该放在 Core、Data 还是
runtime，先看 [现行架构与收敛设计](docs/architecture/architecture.md#architecture-convergence-20261118)，再进入目标模块的
`AGENTS.md`。当前任务的明确要求优先。

<a id="design-principles"></a>

## 八条核心设计原则

**普通单表业务允许仓储实现为空。复杂业务只为必须一起成立的规则增加代码。** 先用业务调用者要写的代码判断设计，再看框架内部怎样实现。新建或审查 DDD4J 项目时使用 `ddd4j-development`，技能不可用时直接按本节和[十条审查标准](#design-review)执行。先看目标分支的 POM、实际类签名和消费方装配，下面的源码示例取自 `feature/2.0.x`。

| 编号 | 业务开发标准 | 在本仓怎样判断 |
|---|---|---|
| DDD4J-01 | **聚合根表达业务行为。** 聚合继承 `AggregateRoot<ID>` 并实现 `id()`。把状态转换和不变量放回聚合，值对象、明细和 DTO 按各自职责建模。 | [TradeOrder](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java) 决定能否确认支付和重复确认的结果。切换 HTTP 入口不改变该判断。 |
| DDD4J-02 | **声明业务查询。** 具体 Query 继承 `Query<M>`，用有值的同名属性表达普通条件。区分取首条、严格唯一、分页与投影查询。 | [业务 Query](ddd4j-samples/AGENTS.md#query) 中 `configCode` 可直接筛选。`first()` 允许多条，`findExactlyOne()` 零条返回空、超过一条报错。业务唯一性还要有数据库约束。 |
| DDD4J-03 | **按表结构复用基础实体。** 先核对主键生成、租户、审计和逻辑删除，再选择技术基类。ORM 注解留在持久化行。 | [五套行映射](ddd4j-samples/AGENTS.md#rows) 中 JPA 为单列自增键继承 `AuditEntityBase` 并显式映射租户，其余四套复用各自的 `TenantAwareEntity`。更新保留主键、租户及创建信息。 |
| DDD4J-04 | **复用对应的聚合仓储。** 领域端口只表达业务需求。技术接口按需继承该端口与本技术的 `*AggregateRepository`，实现类继承对应 `BaseRepositoryImpl` 并实现技术接口。 | [接口与实现](ddd4j-samples/AGENTS.md#repositories) 的模型、行、查询、主键依次为 `<M, P, Q, ID>`，两种 MyBatis 在最前加主表 Mapper。普通仓储可直接继承基类。四套同步订单仓储复用同一业务端口，[R2DBC 订单仓储](ddd4j-samples/ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/R2dbcTradeOrderRepository.java) 使用响应式契约，按订单号读取返回 `Mono<TradeOrder>`。 |
| DDD4J-05 | **由框架接通充血模型和充血查询。** 资源就绪后由适配器注册。同步模型按类型、查询按具体 Query 反查实例。事务局部实例只在回调内可见，响应式实例跟随订阅。 | [注册与反查](ddd4j-samples/AGENTS.md#registry) 区分类型映射和可用实例。业务领域代码无需直接访问 `RepositoryRegistry`，注册也不会开启事务。 |
| DDD4J-06 | **普通 CRUD 从空实现起步。** 先用默认映射和父类方法。只补当前数据访问技术需要的资源、SQL 或特殊转换。 | [配置更新](ddd4j-samples/AGENTS.md#minimal-crud) 只声明模型、查询、行、Mapper 和仓储类型。更新未命中要按失败或空结果处理，禁止转为新增。 |
| DDD4J-07 | **按业务需要加载关联并界定事务。** 可选关联按页批量 `fill`，决定业务是否合法的明细在返回聚合前完整恢复。事务覆盖同一租户下的读、锁、主从写入和失败回滚。 | [技师预约与订单明细](ddd4j-samples/AGENTS.md#relations) 展示两种加载时机。[事务与租户](ddd4j-samples/AGENTS.md#transactions) 区分提交前失败和提交后发布失败。 |
| DDD4J-08 | **同一领域模型接入不同技术。** 宿主负责资源、上下文、事务和生命周期，适配器负责映射及调用形式。保持规则、参数含义、错误和可观察结果一致。 | [七种 Runtime 接线](ddd4j-samples/AGENTS.md#runtime-entries) 展示实际组合。Vert.x 订单路径与 WebFlux 回归测试用 R2DBC 和 Reactor Context，共用支付规则，全程保留响应式返回值。 |

<a id="design-review"></a>

## 十条审查标准

设计前先选最接近的真实用例，交付前对照变更逐项审查。回答适用项时给出调用点、断言或实测结果，注明缺失的证据。下游项目验证所选组合，框架公共变更按[受影响范围](#verification-guide)验证。

| 编号 | 审查问题 | 判断依据 |
|---|---|---|
| R01 | 普通仓储能否留空？ | 去掉同名转调后仍能完成新增、按键读取、更新和删除。区分仓储空类与 Mapper 必需的 SQL。 |
| R02 | 声明查询字段能否得到正确结果？ | 用命中、未命中和重复数据区分首条与严格唯一。分页条件、计数和排序一致。 |
| R03 | 业务变化能否用聚合方法表达？ | 从支付命令追到聚合。金额不符应失败，合法重试不重复变更状态或发事件。 |
| R04 | 是否选对了实体和仓储基类？ | 对照 DDL、泛型及资源绑定。核实五个审计字段的写入者、主键回填和逻辑删除过滤。 |
| R05 | 泛型、映射与注册是否重复实现？ | 同步模型和具体 Query 应找到本次仓储。嵌套调用退出恢复原实例，异步订阅之间互不串用。 |
| R06 | 关联读取是否按需且成批？ | 未请求预约时零次关联读取，请求时按本页去重后的键批查。订单明细完整，分页总数不受影响。 |
| R07 | 事务、租户和失败行为是否一致？ | 跨租户、已删除及不存在的记录不可被更新。验证子项失败回滚、提交后异常、资源清理和响应式取消。 |
| R08 | 换 ORM 或 Runtime 是否要重写业务？ | 比较同一命令的状态、错误和事件。允许连接、装配与返回类型随技术改变，R2DBC 不得阻塞或脱离订阅。 |
| R09 | **新增抽象减少了下游哪些工作？** | 给出具体调用方使用前后的差异。若只增加同名转调、注册步骤、配置或映射层，保留现有实现。 |
| R10 | 新开发者能否只照样例完成业务？ | 从依赖选择、业务声明到装配、失败结果和测试入口走通一条路径。缺关键步骤时补到对应模块指南。 |

[工单契约用例](ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatisplus/repository/WorkorderQueryContractTest.java) 可核对 R01、R02、R05、R06 的基础路径。
[订单交易用例](ddd4j-samples/ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 和 [R2DBC 取消用例](ddd4j-samples/ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java) 可追踪复杂写入。
[样例门禁](scripts/verify-sample-persistence.py) 检查实际依赖、编译类型和指定测试报告。R09 和 R10 还需要审阅下游用法，不能从构建成功推断。

### 新建下游工程

在 `feature/2.0.x` 根目录执行 `python3 scripts/create-project.py ../config-demo --group-id org.example --artifact-id config-demo`，进入新目录执行 `python3 scripts/verify.py`。生成器只创建新目录。它从本页提取 DDD4J-01 至 DDD4J-08 的原则和 R01 至 R10 的问题，再由[业务模板](templates/project/AGENTS.md.tpl)提供下游路径和验收证据。保持两张表的编号、顺序与列含义稳定。

默认交付 JDK 17、MyBatis-Plus 的独立业务模块。宿主提供数据源和已认证的租户。参考 [ConfigSession](templates/project/src/main/java/__package__/infrastructure/ConfigSession.java.tpl) 区分会话级仓储与容器代理，不能在已有事务外重复提交。需要其他技术时先对照[订单样例](ddd4j-samples/AGENTS.md#hosts)选择适配器。不要把样例工件、机器路径或私服凭据写入生成物。

修改[生成器](scripts/create-project.py)、模板或以上标准时，运行 `python3 -m unittest -q scripts/test_project_template.py`。再安装当前维护线工件，在反应堆外生成项目并执行同一验证命令。新项目 CI 必须核对行为与架构报告。R09 和 R10 由审阅者结合调用方和首次接入记录判断。

### 按问题继续阅读

| 你手上的问题                             | 直接入口                                                                    |
|------------------------------------------|-----------------------------------------------------------------------------|
| 要改某个能力，不确定谁拥有它             | [模块与七种宿主](#module-guide)                                             |
| 同一笔支付，写入、发事件和查询结果对不上 | [订单支付的提交点与可观察结果](#payment-guide)                              |
| 正在改依赖、接入新宿主或准备交付         | [按变更选验证证据](#verification-guide) · [三线版本门禁](#dependency-guide) |
| 找到两份说法不同的设计文档               | [辨认现行契约、分支实现和历史快照](#documentation-guide)                    |

## 1. 从业务用例看框架边界

根工程是 Maven 多模块基础库。应用可以自行装配，也可以通过外部 `ddd4j-boot`、`ddd4j-quarkus`、`ddd4j-javalin`
等脚手架启动。本仓负责公共契约、共享算法、后端适配与七种容器的接线。应用选择存储、消息客户端和认证后端，并决定业务事务与资源的生命周期。早期多运行时
ADR 说明了支持多宿主的动机，现行收敛设计将命令、投影的容器装配归入各自
runtime。新增宿主时从当前模块坐标出发。[根 POM](pom.xml) · [多运行时决策](docs/adr/0003-multi-runtime-strategy.md) · [现行模块归属](docs/architecture/architecture.md#architecture-convergence-20261118)

```mermaid
flowchart LR
    HTTP["宿主 HTTP 路由"] -->|"读取租户、参数及当前主体"| UC["应用用例 / 命令执行器"]
    Assembly["宿主启动与 runtime 装配"] -->|"发现处理器、注册 SPI"| Bus["Core 命令总线"]
    HTTP -->|"CQRS 入口分派命令"| Bus
    Bus --> UC
    UC -->|"决定本次事务范围"| Port["业务仓储或事务端口"]
    UC -->|"执行状态转换"| Domain["业务聚合"]
    Port -->|"部署时选择实现"| DB["Data 适配或应用 Mapper / 数据库"]
    UC -.->|"需要跨进程交付时映射集成事件"| MQ["MQ Outbox / broker / 消费方"]
```

箭头表示调用或装配关系。定位 Maven 依赖须从具体消费 POM 出发。领域模型和公共算法可以依赖 Kit 等基础组件。`core`、
`annotation`、`mq-core` 保持对 Spring、MyBatis、Servlet 容器的独立性，starter 与宿主自动配置留在接入层。已有公共
API、序列化格式、数据库映射和失败行为按已有工程的兼容要求维护。[Core 独立性规则](ddd4j-core/src/test/java/io/ddd4j/core/arch/CoreIndependenceTest.java) · [Core 依赖决策](docs/adr/0002-core-zero-deps.md)

<a id="module-guide"></a>

## 2. 按改动找到模块和协作者

根 [pom.xml](pom.xml) 声明 16 个一级模块。表中链接指向各自的维护指南，模块内部的后端清单、配置项、类名和专属契约由对应指南维护。

| 要回答的问题                                 | 改动归属                                                                                                                                                                                           | 需要沿哪条边核对                                                                                                                 |
|----------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| 命令怎样选执行器？聚合怎样回放？             | [ddd4j-core](ddd4j-core/AGENTS.md) 拥有领域模型基类、总线路由、事件存储与投影契约                                                                                                                  | 选一个实际 runtime 和业务执行器观察注册、返回和异常。修改共享 SPI 时也查 Data、MQ 或 Web 的实现。                                |
| 字段标记由谁解释？模型怎样取得 PO 字段名？   | [ddd4j-annotation](ddd4j-annotation/AGENTS.md) 声明标记，[ddd4j-kit](ddd4j-kit/AGENTS.md) 提供属性引用、映射和 JSON 等通用操作                                                                     | `DomainField` 由 Core 的 `DomainModelInfo` 解释，Data 把条件翻译为实际查询。Kit 的调用者决定业务字段和失败处理。                 |
| 保存订单、追加历史、记住视图进度分别改哪里？ | [ddd4j-data](ddd4j-data/AGENTS.md) 实现聚合映射、事件后端、检查点、消息存储及数据扩展                                                                                                              | 当前状态查业务仓储，历史冲突查 `EventStore.append`，投影重启查 `streamId` 与位置仓储。沿调用方找到事务提交点。                   |
| 处理器从哪里发现？停机时谁取消调度？         | [ddd4j-runtime](ddd4j-runtime/AGENTS.md) 把 Core SPI 接入选定容器                                                                                                                                  | 从该容器的注册点、调度器和销毁回调追踪。框架专属事务、线程和资源所有权在此核对。                                                 |
| 谁认证、谁决定权限、谁清理请求？             | [ddd4j-auth](ddd4j-auth/AGENTS.md) 对接身份引擎和授权能力，[ddd4j-web](ddd4j-web/AGENTS.md) 协调请求策略、幂等与异常映射                                                                           | 从实际过滤器查到 `SubjectProvider` 和权限调用，再沿响应、异常或取消回调找清理点。                                                |
| 请求重试、租约和重复消息如何处理？           | [ddd4j-cache](ddd4j-cache/AGENTS.md) 提供命名缓存和后端条件操作，[ddd4j-mq](ddd4j-mq/AGENTS.md) 提供消息协议、Outbox/Inbox 契约、派发协调和 broker 适配                                            | HTTP 租约由 Web 结算。消费去重与业务写入是否同事务，要查 Inbox 存储与消费者。支付重试另由订单状态决定。                          |
| 投影有进度却没有指标，或业务需要可选扩展？   | [ddd4j-metrics](ddd4j-metrics/AGENTS.md) 将投影回调写入 OTel `Meter`。[ddd4j-extensions](ddd4j-extensions/AGENTS.md) 提供 OTel span、MQ 观察器，以及 Excel、许可证、二维码、表达式、通知和插件工件 | 追到实际 runner 或 observer 的注入点。导出器、配置和资源关闭由选择实现的宿主管理。                                               |
| 在哪里验证业务分层和真实宿主接入？           | [ddd4j-ddd-rules](ddd4j-ddd-rules/AGENTS.md) 定义 Clean / COLA 规则，[ddd4j-samples](ddd4j-samples/AGENTS.md) 提供共享订单和七种宿主入口                                                           | 业务测试选择规则和待导入的编译类。订单启动模块直接消费 COLA。Core 与 runtime 的独立性测试和宿主 testkit 有各自的入口。           |
| 改了版本或插件，哪些消费者真正受到影响？     | [ddd4j-bom](ddd4j-bom/AGENTS.md) 管 DDD4J 工件，[ddd4j-dependencies](ddd4j-dependencies/AGENTS.md) 管第三方版本，[ddd4j-parent](ddd4j-parent/AGENTS.md) 提供下游构建默认值                         | 样例聚合继承 `parent → dependencies`，Core 直接继承 `dependencies`。仅 import BOM 的应用获得坐标管理，插件沿真实 parent 链继承。 |

### 七种 runtime 从哪里进入

调整包或增加能力前，先读 [运行时目录标准（第九节，强制）](ddd4j-runtime/AGENTS.md#runtime-layout-standard)
。六项共同职责是命令、事件、国际化、投影、调度、当前主体。`module/` 用于真实的依赖注入模块，`extension/`
用于原生容器扩展回调。每种宿主都要能说明检查点由谁提供，只有确需框架专属仓储适配时才设 `repository/`。迁包同步修改
import、Bean 扫描、反射和 SPI 描述符，按实际接入方式验证。

| 宿主指南                                                       | 从哪里看处理器发现、启停或请求接入                                                                   |
|----------------------------------------------------------------|------------------------------------------------------------------------------------------------------|
| [Spring](ddd4j-runtime/ddd4j-runtime-spring/AGENTS.md)         | 显式配置与 Bean 发现，命令事务由代理包裹。MVC 和 WebFlux 共用这一个 runtime，各自接入 Web 生命周期。 |
| [Guice / Javalin](ddd4j-runtime/ddd4j-runtime-guice/AGENTS.md) | `GuiceDddModule.basic()` 安装基础绑定，投影等能力按需安装。Javalin 自己管理 HTTP 路由。              |
| [Quarkus](ddd4j-runtime/ddd4j-runtime-quarkus/AGENTS.md)       | ArC/CDI 和启动、关闭事件。检查投影时还要看普通模式或 `durable` 模式实际选中了哪个 Bean。             |
| [Micronaut](ddd4j-runtime/ddd4j-runtime-micronaut/AGENTS.md)   | Bean 工厂和条件配置决定哪些服务参与装配，原生请求传播上下文负责切换线程。                            |
| [Vert.x](ddd4j-runtime/ddd4j-runtime-vertx/AGENTS.md)          | 显式创建运行时、安装路由。留意 event loop、worker 及投影定时器分别由谁管理。                         |
| [Helidon](ddd4j-runtime/ddd4j-runtime-helidon/AGENTS.md)       | MP 从 CDI 扩展及服务描述符接入，SE 有显式装配路径。                                                  |
| [Dropwizard](ddd4j-runtime/ddd4j-runtime-dropwizard/AGENTS.md) | Bundle 向 `Environment` 注册资源，由宿主生命周期启动和关闭。                                         |

## 3. 核心链路及必须保持的契约

先确定业务需要保存什么。维护现有订单状态，用业务仓储；要求按历史版本还原聚合，用事件存储；要求独立查询模型，为它选择刷新来源与进度策略；要求跨进程可靠交付，再为写用例装配
Outbox。四种需求可以组合。判断某条链路具备哪种保证，要能从实际入口追到存储、提交和失败处理。[CQRS 与事件溯源基础能力](docs/cqrs-es-base-capabilities.md) · [可靠投递与投影条件提交决策](docs/adr/0007-integration-event-delivery-and-projection-commit.md)

### 3.1 聚合与仓储

仓储 API
和聚合便捷入口见 [AggregateRoot](ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java)、[Repository](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/Repository.java)、[RepositoryRegistry](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/RepositoryRegistry.java)。

- `Repository<M, ID>` 的最小实现承诺是 `findById`、`save`。分页、条件查询、批量操作等按实现提供，部分默认抛出不支持异常；业务端口只声明用例需要的能力。
- 应用服务界定事务并取得业务端口。同步便捷入口由 [AbstractAggregateRepository](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/AbstractAggregateRepository.java)
  解析泛型并按作用域登记。`GLOBAL` 只保存能解析当前事务资源的稳定实例。`SCOPED` 同步仓储用 `withRepository` 包住操作，R2DBC 用 `contextWrite`。
  `STORAGE` 仅供专用存储协议。遇到多个具体 Query 映射同一模型，宿主在首次绑定前指定默认 Query。
  [Clean 规则](ddd4j-ddd-rules/ddd4j-ddd-rules-clean/src/main/java/io/ddd4j/ddd/clean/rules/CleanDDDLayerRules.java) 禁止业务 `domain` 直接依赖 `RepositoryRegistry`、`Contexts` 与 `mq.integration`。
- [同步聚合仓储](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/AggregateCrudRepository.java) 上，`aggregate.save()` 走 `saveOrUpdate`，
  `aggregate.update()` 走 `updateById`。五套普通业务仓储的 `repository.save(model)` 用于新增。
  [响应式仓储](ddd4j-data/ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/repository/R2dbcAggregateRepository.java) 直接组合 `findFirst`、`page`、`updateById`，不调用同步充血方法。
- `apply(event)` 执行事件处理并登记未提交事件；`loadFromHistory` 回放历史，不产生新的未提交事件。处理器优先匹配
  `@EventHandler`，兼容 `on<Type>`。回放尊重 `ignoreOnReplay`，缺失处理器会失败。
- [Query](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/Query.java) 是持久化条件 DSL；`QueryBus`
  接收的是业务查询对象。两者不可混为一层。涉及 PO 字段时使用已有 `withPO(...)` 范围表达能力。

### 3.2 命令、查询与事务

```text
框架发现 CommandExecutor
  → 组装 DefaultCommandBus 路由
  → 运行时命令入口建立事务（适用时）
  → 按命令精确运行时类型选择执行器
  → 返回 core R<T> 或传播异常
```

[DefaultCommandBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
负责公共路由：重复注册在装配阶段失败，未注册命令在执行时失败；缺失路由发现钩子供运行时扩展，成功发现后缓存。[DefaultQueryBus](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/DefaultQueryBus.java)
直接返回查询处理器结果，不额外套一层 `R`。

[SpringCommandBus](ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/command/SpringCommandBus.java)
在单例初始化后发现执行器，组合委派给 core，并通过事务代理包装 `execute`。 **该代理的默认事务配置下，执行器正常返回（含业务失败
`R`）会提交，抛出运行时异常则回滚。** 默认构造和显式传入 `CommandRegistry`
两种装配在 [SpringCommandTransactionTest](ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/command/SpringCommandTransactionTest.java)
中分别通过 Spring 代理和 H2 断言提交与回滚。不能把“失败 `R`
未回滚”直接当作缺陷，也不能在修复中默默改变传播方式、执行线程或异常契约。设计依据见 [命令总线 ADR](docs/adr/0004-command-bus-design.md)。

### 3.3 事件存储与事件溯源仓储

[EventStore](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/eventstore/EventStore.java)
提供追加、聚合全量读取、版本区间读取、全局位置读取。三个参数含义必须分开：

| 概念              | 含义                                                   |
|-------------------|--------------------------------------------------------|
| `version`         | 单个聚合事件流内部的版本                               |
| `position`        | 跨聚合事件流的全局读取位置                             |
| `expectedVersion` | 本次追加的乐观并发前提；冲突应整批失败，不允许部分写入 |

[DefaultEventSourcingRepository](ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/DefaultEventSourcingRepository.java)
读取事件后通过 `loadFromHistory` 重建聚合，保存时追加未提交事件， **追加成功后才清理待提交事件**。当前版本跟踪按聚合对象身份隔离，同
ID 的两个副本各自保留加载版本；不能改回按 ID 共用版本，否则旧副本会被错误接受。未被当前仓储跟踪的外部实例仍保留读取当前流版本的既有回退，不把该兼容行为描述为外部快照的并发保护。

修改 SPI 或后端时同时看 [事件存储 ADR](docs/adr/0005-event-store-spi.md) 与对应 data 模块指引，特别验证版本冲突、历史区间和全局位置分页。

### 3.4 投影检查点、事务与指标

`ProjectionRunner.runOnce` 先取得本实例中 `streamId` 的执行权，从上次检查点读取源事件块。`nextEventNumber`
是读取器给出的下一次读取位置。空块也可能前进，过滤后的事件个数不足以推算这个位置。[Core 运行器](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java)

| 实际装配                       | 谁写视图、谁推进位置                                                                                                                                     | 失败后观察什么                                                                                                                                                                                                                                                                                                                        |
|--------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 默认 runner                    | 有事件才调用 `view.handleEvents`，下一位置变大才更新位置仓储。                                                                                           | 视图异常会中止本轮推进。若视图已产生副作用而位置保存失败，重试可能再次处理同一批；原子性取决于它们是否加入同一事务。                                                                                                                                                                                                                  |
| 显式注入 `ProjectionCommitter` | runner 把预期旧位置、新位置和视图回调一起交给提交器。JPA 实现校验位置，在活动事务内处理视图与位置。                                                      | `SUPERSEDED` 代表这批已被其他执行者越过，跳过视图工作。`FAILED` 走失败路径。同一 runner 的互斥只保护当前实例。[提交契约](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionCommitter.java) · [JPA 提交器](ddd4j-data/ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitter.java) |
| Quarkus `durable`              | `QuarkusProjectionRunner.runOnce` 以 JTA 包住 Core 的运行过程，CDI 可提供 `ProjectionMetrics`。Core 在方法返回前发出完成回调，之后外层事务才有最终结果。 | 看持久化结果查视图与检查点。看指标查实际注入的实现和宿主 `Meter`。缺省回退 Noop，七个 runtime 均未直接引入 `ddd4j-metrics`。[Quarkus 事务入口](ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/projection/QuarkusProjectionRunner.java) · [指标口径](ddd4j-metrics/AGENTS.md)                                      |

怎样判断一次“位置没有前进”是否符合预期？JPA 的 PostgreSQL 用例先把位置写为 11，再让旧执行者按预期位置 7 申请推进到
19。断言要求结果为 `SUPERSEDED`、视图回调未执行、持久位置仍为 11。若竞争发生在视图写入期间，用例则断言抛出并发异常，回滚后保留另一个事务的进度。这个例子适用于装配了
JPA
条件提交器的路径。[两个竞争场景的断言](ddd4j-data/ddd4j-data-event-store-jpa/src/test/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitterPostgresIT.java#L131)

首次运行会产生默认位置值对象。Spring
的持久化适配器需要把它转换为自己的实体。多视图运行可以选择传播失败或按视图隔离，连续失败回调用于告警，实际调度和取消由宿主管理。[Spring 检查点转换](ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/repository/legacy/SpringJpaProjectionPositionRepository.java)

### 3.5 MQ 可靠投递与生命周期

应用把需要公开的领域事件映射为稳定的集成事件。要求业务写入和待投递记录同时生效时，应用与存储适配器须让两次写入共享同一事务。
`MQClient` 统一初始化、生产、消费和启停接口。broker 适配器负责原生确认、offset/ack、重投和路由语义。 **调用返回、broker
确认、业务处理完成、消费提交是不同阶段。**

| 入口                                                                                                                                                                                             | 实际保证与修改边界                                                                                                                                                                                                                                                                                                     |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [MQOutboxDispatcher](ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java)                                                                                          | 先领取记录，在存储事务外发送，再由租约所有者确认。若 `sender.send` 正常返回而 `markPublished` 抛错，本轮记为 `confirmationLost`，保留租约供到期接管。排查重复投递应沿同一个 `messageId` 查发送和消费记录。[确认丢失的断言](ddd4j-mq/ddd4j-mq-core/src/test/java/io/ddd4j/mq/delivery/MQOutboxDispatcherTest.java#L128) |
| [MQInboxProcessor](ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQInboxProcessor.java)、[MQInboxStore](ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQInboxStore.java) | 同一个 `consumerId` 再次收到同一 `messageId` 时跳过处理，另一个消费者可以独立处理。核对实际存储是否把去重标记与业务写入放进同一事务。[消费去重断言](ddd4j-mq/ddd4j-mq-core/src/test/java/io/ddd4j/mq/delivery/MQInboxProcessorTest.java#L34)                                                                           |
| [KafkaMQClient](ddd4j-mq/ddd4j-mq-kafka/src/main/java/io/ddd4j/mq/kafka/KafkaMQClient.java)                                                                                                      | 同一 `poll()` 可包含多个分区。某分区失败时不得遗失其他分区已拉取但未处理的记录，也不能提交越过失败记录的 offset。                                                                                                                                                                                                      |
| [RabbitMQClient](ddd4j-mq/ddd4j-mq-rabbitmq/src/main/java/io/ddd4j/mq/rabbitmq/RabbitMQClient.java)                                                                                              | `basicConsume()` 的注册结果必须进入启动状态机；不能异步吞掉订阅失败后仍报告 READY。                                                                                                                                                                                                                                    |

启动状态为 `NEW → STARTING → READY / DEGRADED / FAILED → STOPPED`。启动 checkpoint
用于失败清理：必选监听器失败回滚并阻断启动，可选监听器失败清理本次资源后降级；关闭时遵守资源依赖顺序与所有权，不销毁外部传入的连接。详见 [MQ 启动生命周期计划](docs/superpowers/plans/2026-09-10-mq-startup-lifecycle.md)。

### 3.6 ORM、Web 与上下文

**ORM 适配。** 同一业务仓储按实际 Mapper 选择原生 MyBatis 或 MyBatis-Plus。两者都有 `MybatisAggregateRepository`，本线分别位于
`io.ddd4j.data.mybatis.repository` 和 `io.ddd4j.data.mybatisplus.repository`。分别复用
`io.github.easy4j:mybatis-enhance-extension` 与 `io.github.easy4j:mybatis-plus-enhance-extension`
，不要在本仓库重造上游通用增强能力。依据见 [MyBatis 集成规格](docs/superpowers/specs/2026-11-24-mybatis-enhance-integration.md)。

MyBatis-Plus
的 [Ddd4jMybatisConfigurer](ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/config/Ddd4jMybatisConfigurer.java)
组织租户、权限、乐观锁、防全表更新删除、分页、可选加密与签名、结果回填及 SQL
观察；数据范围与自定义权限处理器入口互斥。[Ddd4jTenantContext](ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/context/Ddd4jTenantContext.java)
将增强组件桥接到 DDD4J `ThreadContext`。涉及这些问题时先查接线与作用域，再改 Mapper。

**Web、鉴权与请求上下文。** 一次受保护的请求跨过四个责任点。

1. Web 适配器提取请求、租户与追踪信息。公共生命周期按路由选择 `DISABLED`、`OPTIONAL` 或 `REQUIRED`。选择 Bearer 时，认证器从
   `Contexts` 查找 `SubjectProvider`（先查 `ThreadContext`，再查 `BaseContext`），再调用
   `subject.verify(token)`。[Web 请求生命周期](ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebRequestLifecycle.java) · [Bearer 入口](ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/auth/BearerSubjectAuthenticator.java)
2. Sa-Token 根据令牌查身份。Shiro 与 Spring Security
   的适配器读取宿主已建立的当前身份，凭证须先经过原生认证链。端点或原生过滤器提出所需权限，由相应授权后端判定。认证失败、缺少操作权限和聚合拒绝状态转换，分别从这三个位置追查。[主体与授权](ddd4j-auth/AGENTS.md)
3. 启用通用幂等时，`WebIdempotencyLifecycle` 组织租约，`CacheIdempotencyGuard` 经 `CacheKit` 调用具备 `CasCache`
   能力的后端，按本次所有者条件完成或释放。应用可以为支付等已具备业务重试语义的操作提供自己的策略。[幂等生命周期](ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/idempotency/WebIdempotencyLifecycle.java) · [缓存租约](ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/idempotency/CacheIdempotencyGuard.java)
4. 宿主接收响应、异常或取消信号，把异常映射为 HTTP 结果，并在正确的执行上下文结算租约、释放身份。同步路径在 `WebContextScope`
   中保存和恢复上下文及 MDC。WebFlux 使用 Reactor Context，Vert.x 借助 `RoutingContext` 在 worker 临时绑定，Micronaut
   使用传播上下文。排查串租户或身份泄漏时，应包含实际线程切换和退出路径。[同步作用域](ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebContextScope.java) · [各适配器的清理点](ddd4j-web/AGENTS.md)

例如，某个受幂等保护的请求写出了 HTTP 409。MVC 的 `afterCompletion` 以「无异常且状态小于 400」判定成功，因此释放租约。WebFlux
的 `usingWhen` 按响应式终止信号结算，下游正常完成并写出 409 时走完成分支，异常或取消才释放。排查“同样的状态码为何重试行为不同”，要同时记录宿主、HTTP
状态和请求如何结束。[MVC 流程说明](docs/webmvc-flow.md) · [MVC 收尾实现](ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptor.java#L173) · [WebFlux 流程说明](docs/webflux-flow.md) · [WebFlux 收尾实现](ddd4j-web/ddd4j-web-webflux/src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxFilter.java#L216)

**工作单元与补偿。** [UnitOfWork](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/uow/UnitOfWork.java)
管理提交/回滚回调与状态；[Saga](ddd4j-core/src/main/java/io/ddd4j/core/cqrs/saga/Saga.java)
在内存中顺序执行、失败逆序补偿。它们本身不提供数据库事务管理或持久化工作流恢复。

<a id="payment-guide"></a>

## 4. 沿一笔支付确认找到真实提交点

七种 Runtime 的 28 个宿主共享七个按职责划分的模块，并按运行方式选择五种持久化实现之一。遵守[样例 COLA 目录规范](ddd4j-samples/AGENTS.md#order-modules)。
`ddd4j-sample-client` 定义命令、分页输入及返回视图，`ddd4j-sample-domain` 持有聚合和业务端口，`ddd4j-sample-app` 编排用例并维护读模型，`ddd4j-sample-adapter-http` 转换
HTTP 输入输出，`ddd4j-sample-infrastructure-common` 共享四表 DDL 和行映射，`ddd4j-sample-bootstrap` 装配同步与响应式交易服务、总线和发布器，`ddd4j-sample-testkit`
提供跨宿主验收支持。普通、CQRS、Sa-Token、Shiro 各组样例复用这套业务。[Spring 入口](ddd4j-samples/AGENTS.md#spring-hosts) 使用传统 XML 配置，提供无鉴权 MVC、CQRS、Sa-Token、Shiro 四个同级 WAR。`goods_spu`、`goods_sku` 保存目录报价，`trade_order`、
`trade_order_item`
保存订单及其成交快照。[样例模块指南](ddd4j-samples/AGENTS.md) · [四表交易规格](docs/superpowers/specs/2026-11-25-catalog-trade-sample.md)

要验证商品 CRUD，先看[普通 MVC 的新旧订单调价用例](ddd4j-samples/ddd4j-sample-spring/README.md#用同一规格验证新旧订单)。[四表实现说明](ddd4j-samples/AGENTS.md#沿真实的调价请求理解四表-crud)给出仓储继承、事务、授权、缓存和投影入口。MVC 以 `R.success` 明确返回客户端视图，保留创建的 HTTP 201 与各类失败状态。维护商品规格必须经过所属聚合，订单明细保存成交时的事实。

独立商品和 RBAC 也按这套分层组织。在 `domain` 定义模型和仓储端口，在 `app` 编排用例，在 `infrastructure-common` 提供内存仓储，在 `bootstrap` 创建每个应用自己的实例。
例如，修改授权关系应先查 [RbacService](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/rbac/RbacService.java)。更换登录后端只调整宿主装配，避免复制用户、角色或权限模型。[共享边界和用例](ddd4j-samples/AGENTS.md#order-modules)

以 Javalin CQRS 样例的 `POST /orders/catalog/orders/{orderNo}/payment` 为例。宿主把 `Idempotency-Key`、`X-Tenant-Id`
、订单号和正文交给 `CatalogEndpoints` 四参入口。入口要求非空幂等键，`CatalogCqrs` 使用宿主组装的 `JavalinCommandBus`，共享
`CatalogApi` 将分值金额解析为 `ConfirmTradePaymentCmd`
。Vert.x 使用响应式执行器，复用相同的命令和聚合，详见[持久化选择表](ddd4j-samples/README.md#在-20x-选择持久化实现)。[实际路由与装配](ddd4j-samples/ddd4j-sample-javalin-cqrs/src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java) · [共享端点](ddd4j-samples/ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java) · [命令构造](ddd4j-samples/ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)

```mermaid
sequenceDiagram
    participant H as Javalin / CatalogCqrs
    participant B as JavalinCommandBus / CatalogCommands
    participant A as CatalogService
    participant T as 租户事务 / MyBatis-Plus
    participant O as TradeOrder
    participant E as DomainEventPublisher
    H ->> B: 共享入口提交 ConfirmTradePaymentCmd
    B ->> A: confirmPayment(command)
    A ->> T: execute(tenant)，按订单号加行锁
    T -->> A: 返回锁定的订单和成交明细
    A ->> O: confirmPayment(金额, 时间, 请求键)
    alt 首次有效支付
        O -->> A: 新状态和支付确认事件
        A ->> T: updateById 并重读订单
        T -->> A: session.commit() 后返回
        A ->> E: publish(支付确认事件)
    else 原键与实付金额相同
        O -->> A: 保留当前状态，响应重建首次支付快照
        A ->> T: 正常结束事务，无新增写入或事件
    else 请求键、金额或状态冲突
        O -->> A: 抛出领域异常
        A ->> T: 异常退出并关闭未提交会话
    end
```

**沿写路径找提交者。** `CatalogCommands` 把命令交给 `CatalogService.confirmPayment`。服务在租户事务内通过 `lockByOrderNo`
锁定订单，核对成交金额和首次支付请求键摘要。Javalin 选用的 `MybatisPlusTradeSession` 持有 `SqlSession` 并提交。事务返回后，`CatalogService.change`
才发布领域事件，所以发布异常时订单可能已经确认。[命令执行器](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java) · [状态转换](ddd4j-samples/ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java#L346) · [发布点](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) · [提交点](ddd4j-samples/ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java)

**沿装配判断是否会产生 Outbox 记录。** 默认 `CatalogRuntime.assemble` 使用三参 `CatalogService`。可靠下单另有一条可选路径，需同时提供
`ReliableEventWriter`、事件映射器和非空目标。`place` 在事务回调里保存订单并调用 `writer.append`。支付确认走 `change`
，即使下单启用了可靠写入，也不能据此期待支付生成 Outbox
记录。[默认装配](ddd4j-samples/ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java#L108) · [可选下单写入](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java#L158) · [写入失败的契约用例](ddd4j-samples/ddd4j-sample-app/src/test/java/io/ddd4j/sample/app/ReliableCatalogServiceTest.java#L88)

**按外部可见结果定位。** 以下是仓内 HTTP 探针对一张 2500 分订单规定的预期。前提是请求已获写权限，CQRS
场景在支付前已显式生成待支付快照。[支付与重试规格](docs/superpowers/specs/2026-11-25-catalog-trade-sample.md) · [探针输入和断言](ddd4j-samples/scripts/check_catalog_trade.py#L39)

| 操作                                           | 预期结果                                                                 | 不符时先查                                                                                                                                                                                                                                                                                                                                                                        |
|------------------------------------------------|--------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 先不带幂等键付 2500 分，再带非空键付 2499 分   | 分别返回 400 和 409，订单仍待支付                                        | 前者查四参 HTTP 入口，后者查锁内的成交金额。                                                                                                                                                                                                                                                                                                                                      |
| 带键付 2500 分，再以同一键和金额重试           | 两次均为 200，重试返回原快照与原支付时间。已确认后再付 2499 分仍为 409。 | 查 `TradeOrder.confirmPayment` 对原订单的返回，以及应用层跳过更新、通过 `paymentSnapshot()` 恢复首次审计的分支。                                                                                                                                                                                                                                                                                               |
| 支付后查询已生成的 CQRS 快照，然后显式重建再查 | 第一次仍可读到 `AWAITING_PAYMENT`，重建后读到实付 2500 分。              | `CatalogOrderView.handle` 只查进程内快照，`rebuild` 才按租户与订单号重读已提交的交易表。重启丢失的快照也从四表重建。[视图实现](ddd4j-samples/ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/CatalogOrderView.java#L76) · [重启重建用例](ddd4j-samples/ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java#L160) |

<a id="verification-guide"></a>

## 5. 开发入口与验证方法

### 5.1 从已有事实继续

- 先确认真实仓库、分支、工作区与暂存区，读取相关目录指令。保留已有修改， **禁止使用 worktree**。已核实且未变化的事实直接复用。
- 仓库沿用 [Superpowers specs](docs/superpowers/specs/) / [plans](docs/superpowers/plans/)
  ；复杂变更先找已有规格及未完成任务，简单文档修正不另建流程。不更改验收标准来迁就缺陷。
- 有 `.codegraph/` 时优先用 `codegraph_explore` 或 `codegraph explore "具体符号或问题"`
  定位源码与调用关系。索引过时、工具不可用或结果不足时说明限制，回退到定向 `rg` 和当前文件；不自行初始化或重建索引。静态调用图不证明运行时验收。
- 缺陷修复遵循目标回归红灯 → 最小实现 → 目标及受影响回归。依赖解析、编译或环境失败不算行为红灯；不因修复一个文件而清理全部历史风格。

### 5.2 核心链路的现有回归入口

| 修改范围                          | 优先检查 / 执行的测试                                                                                                                                                                                                                                                                                               |
|-----------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 命令路由、返回契约                | [DefaultCommandBusCompatibilityTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/command/DefaultCommandBusCompatibilityTest.java)、core `RTest`；涉及 Spring 事务时加 `SpringCommandTransactionTest`                                                                                                                |
| 事件追加、聚合副本版本            | [EventStoreContractTest](ddd4j-core/src/test/java/io/ddd4j/core/cqrs/eventstore/EventStoreContractTest.java)、[DefaultEventSourcingRepositoryMustTest](ddd4j-core/src/test/java/io/ddd4j/core/ddd/repository/DefaultEventSourcingRepositoryMustTest.java)，以及所改后端的存储契约                                   |
| Spring 首次检查点与重启续读       | [SpringJpaProjectionPositionDatabaseTest](ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/repository/legacy/SpringJpaProjectionPositionDatabaseTest.java)                                                                                                                                          |
| Kafka 多分区失败重投              | [KafkaConsumerBatchRetryTest](ddd4j-mq/ddd4j-mq-kafka/src/test/java/io/ddd4j/mq/kafka/KafkaConsumerBatchRetryTest.java)，以及原生 broker 往返测试                                                                                                                                                                   |
| RabbitMQ 订阅与启动清理           | [RabbitMQConsumerStartupTest](ddd4j-mq/ddd4j-mq-rabbitmq/src/test/java/io/ddd4j/mq/rabbitmq/RabbitMQConsumerStartupTest.java)，以及原生消费确认测试                                                                                                                                                                 |
| 容器发现、请求结束及清理          | [runtime-testkit](ddd4j-runtime/ddd4j-runtime-testkit/AGENTS.md) 和 [web-testkit](ddd4j-web/ddd4j-web-testkit/AGENTS.md) 提供共用契约，再选择目标框架的代理、原生请求或取消回调用例。改包时对照 [运行时目录检查](scripts/test_runtime_package_layout.py)。                                                          |
| 支付金额、同金额重试、事务后发布  | [CatalogTradeTest](ddd4j-samples/ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 观察 MySQL 订单状态与事件。若只在单个宿主出错，再查该宿主的 HTTP 测试。                                                                                                                        |
| Clean / COLA 包规则与订单样例分层 | [架构自检脚本](scripts/verify-architecture.sh) 选择两个规则叶模块及上游。订单启动模块是下游，其 [CatalogArchitectureTest](ddd4j-samples/ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java) 在全仓单测中检查生产类，并显式导入违规接口检验 COLA 规则能否识别领域依赖应用层。 |
| 视图更新、检查点条件提交、指标    | [JPA 提交器数据库用例](ddd4j-data/ddd4j-data-event-store-jpa/src/test/java/io/ddd4j/data/event/store/jpa/JpaProjectionCommitterPostgresIT.java) 观察视图与位置。指标口径另查 [OTel 指标用例](ddd4j-metrics/src/test/java/io/ddd4j/metrics/OpenTelemetryProjectionMetricsTest.java)。                                 |

命令从仓库根目录执行，使用 `./mvnw`。`-am` 构建上游；测试在消费模块时选择消费模块。下面第一条是定向回归，第二条用于受影响模块完整验证，不要求无关任务执行。

```sh
./mvnw -pl ddd4j-core -am -Dtest=DefaultCommandBusCompatibilityTest,EventStoreContractTest,DefaultEventSourcingRepositoryMustTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-core -am verify
```

`failIfNoSpecifiedTests=false` 仅允许上游缺少同名用例；必须在目标 Surefire 报告中看到测试实际执行。原生 broker / 数据库契约使用现有
Testcontainers，缺少 Docker 或服务时明确未验证范围，不用 Mock 或编译通过代替。已通过的检查仅在相关源码、输入或环境变化时重跑。

### 5.3 门禁与交付证据

Java / 构建变更提交前按影响范围执行下列检查及模块要求；脚本修改还需运行对应自测。纯文档修改检查内容、链接与
`git diff --check`，不机械启动 Maven。

```sh
python3 scripts/check_no_records.py
bash scripts/verify-java-style.sh
bash scripts/verify-architecture.sh
bash scripts/check-bom-alignment.sh
```

- [verify.yml](.github/workflows/verify.yml) 包含单元/契约、原生容器集成、覆盖率及供应链门禁。覆盖率有模块白名单，不能把局部阈值说成全仓覆盖率；实际范围以工作流与
  POM 为准。
- [release-candidate.yml](.github/workflows/release-candidate.yml) 另有公开 API、性能及云 MQ 等发布证据要求。公共 API
  变更需检查消费方，并使用项目已有兼容性门禁，不能只凭当前 reactor 编译成功判断兼容。
- 提交、推送、部署按当前授权执行；明确授权无需重复确认。提交前核对暂存范围，推送后核对远端 SHA；要求跟踪 CI
  时跟踪对应提交到终态，分别报告成功、失败、取消、跳过及未运行。
- 历史失败与本轮新增失败分开报告，既不冒充通过，也不扩大无关修复。后续提交取消旧工作流时先检查包含关系，不擅自重跑旧任务干扰新一轮
  CI。交付包含实际验证、剩余问题及工作区状态，不把 CI 通过等同于部署成功。

<a id="dependency-guide"></a>

## 6. 三线兼容与依赖维护

| 分支                    | JDK | Spring 基线 | Spring 适配器命名空间 |
|-------------------------|-----|-------------|-----------------------|
| `feature/1.0.x`         | 8   | 5.3.x       | `javax`               |
| `feature/2.0.x`         | 17  | 6.x         | `jakarta`             |
| `feature/3.0.x`         | 21  | 7.x         | `jakarta`             |

各线工件版本取自当前分支根 [pom.xml](pom.xml) 的 `revision`。Servlet 对应 1.0.x 的 `javax.servlet` 4.x / Java EE 8，以及
2.0.x、3.0.x 的 `jakarta.servlet` 6.x；Jakarta EE 10 接入方还应核对具体宿主支持的 API 小版本。具体补丁版本、Wrapper、Servlet/JPA
API 以各线 POM 和 `.mvn/` 为准。其他运行时按各自平台 BOM 核对，不能机械替换全部 `javax` / `jakarta`。

- 当前分支修复不自动授权其他线；授权同步后保留各线基线，先同步行为与同义回归，再适配语法和依赖 API。需隔离时使用独立临时克隆，不扰动已有脏目录。
- [三线映射策略](config/parity/three-line-policy.json) 的哈希锁定源码与验证依据。验证对应行为后只更新相关精确映射，不能仅刷新哈希、扩大排除或降低门禁来接受未经验证的差异。
- 第三方版本集中维护在 [ddd4j-dependencies/pom.xml](ddd4j-dependencies/pom.xml)
  ，家族归属见 [dependency-version-owners.policy](scripts/dependency-version-owners.policy)
  ；必要时同步 [.github/dependency-policy.json](.github/dependency-policy.json)。属性、直接管理项、导入
  BOM、模块实际依赖是不同层次，须检查有效模型和解析树。
- 依赖维护只在任务需要时进行。可用已有 Versions 插件查询候选，结合官方发行说明、元数据和安全公告，保持本线 JDK、命名空间、公共
  API。默认稳定版本，拒绝新引入 preview / Alpha / Beta / RC / MD 候选；已确认使用的预发布依赖可做授权范围内的必要修复。
- 版本变更验证属性布局、家族归属、实际解析和受影响回归。未被 reactor 使用的管理制品也须确认可解析性与 JDK
  字节码基线，不能用聚合构建成功代替。
- CVE 报告说明坐标、版本、上游来源、修复版本和命中范围，区分实际依赖、管理目录及重复命中。企业制品不可用或修复跨越兼容基线时记录阻塞并继续其他可修复项；不删元数据、不擅加豁免、不降低阈值。坐标迁移、依赖退出和自行回补须明确其影响。

### 6.1 依赖安全验收（强制）

先确定编译线，再决定能否升级。用项目的 Maven Wrapper 和该线 JDK 生成两份清单。第一份覆盖实际类路径，包括样例、测试、provided 和独立消费工程。第二份合并公开 BOM 的直接声明与 Maven 展开 import 后的有效版本。范围内按 Maven 坐标和版本核对覆盖率。两份清单分别判定，同一公告跨范围出现时须同时保留来源。

| 维护线 | 选型边界 | 合并和发布条件 |
|---|---|---|
| `feature/3.0.x` | JDK 21、Spring 7、Jakarta。优先维护中的稳定版本，必要时迁移旧坐标。 | 两份报告各自零已知漏洞。低危、未知和未提供修复版本的条目也阻断，不能借用旧线登记。 |
| `feature/2.0.x` | JDK 17、Spring 6、Jakarta。保持 ORM、Servlet 和各宿主的兼容范围。 | 能兼容修复的必须修复。日常 Verify 与 Maven 发布共用第 3 条逐项复核规则。未复核项不分风险级别均阻断。 |
| `feature/1.0.x` | JDK 8、Spring 5.3、javax。校验基础字节码、日志绑定与容器 SPI。 | 与 2.0.x 相同。只在对应宿主内保留必要的旧族，禁止把旧版本扩散给其他宿主。 |

1. 从报告回查传递路径及管理来源。先使用同族修复版，再考虑调整 BOM 优先级。对旧路径做定点排除并声明实际替代依赖。在 `ddd4j-dependencies` 统一版本，核实有效 POM 与消费侧解析树；不能只改属性值。
2. 不再托管的旧 API 需要下游迁移。Commons Lang 2、Configuration 1、HttpClient 3 分别迁到 Lang 3、Configuration 2、HttpClient 5。旧 Commons SSL 改用 JSSE 与 HttpCore 5。Bouncy Castle 的 `jdk15on` 改用 `jdk18on`。Shiro 3 使用标准 Jakarta 制品，原 Hazelcast 缓存通过 JCache 接入。替代坐标由[对齐策略](config/dependencies/alignment-policy.json)逐项验证，不能假定 API 二进制兼容。
3. 兼容线确实无修复时，在[逐项复查清单](config/dependencies/legacy-cve-review.tsv)记录分支、坐标、版本、公告、作用范围、风险级别、上游候选、阻碍和复查条件。范围从 managed 扩展到 reactor 需要重新核对。1.0.x、2.0.x 的日常 Verify 与 Maven 发布都执行 `./scripts/scan-cve.sh --publication`。每条告警须与本线登记的坐标、版本、公告、范围、严重度和上游修复版本匹配，且兼容障碍、复查条件完整。新修复候选、未知风险和未匹配项仍阻断。保留原始报告、评分及发布判定清单。周检和候选验收仍使用原阈值。3.0.x 所有入口均要求两份报告各自零告警。修复后同步移除相应记录。
4. 安装本线产物后，设置 `DDD4J_ENABLE_CVE_SCAN=true` 和实际的 `DDD4J_BRANCH`，按当前入口运行 [scan-cve.sh](scripts/scan-cve.sh)。核对 `trivy.json` 与 `managed-bom-trivy.json`。PR 以目标线为准，发布前核对检出版本。扫描失败、缺包、无效报告、未复核的新条目都阻断。禁止屏蔽未修复项、改分、删测试、跳过范围或把旧报告当作本次通过证明。

每次说明本次解析的版本、报告覆盖数、遗留原因及剩余门禁。[验收规格](docs/superpowers/specs/2026-12-21-dependency-acceptance.md)与[扫描实现](scripts/dependencies/scan_vulnerabilities.py)共同说明复核步骤。

遇到 BOM 覆盖，先确定依赖家族和受影响的消费模块。Micrometer 指标与 Tracing 分别使用 `micrometer.version` 和
`micrometer-tracing.version`。Netty 默认 4.2 线使用 `netty.version`，仍需 4.1 的消费路径使用 `netty-4_1.version`
。优先在引入异常传递依赖的地方排除该坐标，再显式声明由中央目录管理的依赖。验收落在该模块实际解析的家族版本和 JDK
字节码上。[版本归属与接入指南](ddd4j-dependencies/AGENTS.md)

| 改动                         | 到哪里找证据                                                                                                                          |
|------------------------------|---------------------------------------------------------------------------------------------------------------------------------------|
| 新增可发布工件               | [BOM 对齐脚本](scripts/check-bom-alignment.sh) 检查 reactor 发布 JAR 和 DDD4J BOM 坐标。                                              |
| Spring 家族升级              | [三线 Spring 门禁](.github/workflows/spring-version-alignment.yml) 固定各分支输入，使用对应 JDK 检查目标分支的有效 Maven 模型。       |
| 2.0.x 同模块混版或字节码过高 | [依赖族门禁](.github/workflows/dependency-family-alignment.yml) 从属性归属、BOM 优先级追到消费模块的解析树与字节码。                  |
| 三线结构或行为差异           | [三线收敛工作流](.github/workflows/three-line-convergence.yml) 按各分支实际路径与映射收集证据。修复漂移时保留门禁和对应版本线的约束。 |

2.0.x 的属性和依赖族检查可从仓库根目录执行。

```sh
python3 scripts/verify_dependency_property_layout.py ddd4j-dependencies/pom.xml
python3 scripts/verify_dependency_family_alignment.py --root . --output target/dependency-families --check-bytecode
```

## 7. 编码与协作约定

- **所有版本、修复、集成及备份分支禁止声明 Java `record`**，覆盖生产、测试、样例及受 Git 管理的 Java 文档片段。不可变值对象用普通
  final 类、final 字段、显式构造器；保留访问器、构造验证、值相等性与 JSON 契约。类型迁移须验证编译、序列化和行为。门禁脚本默认选取
  Git 跟踪及未忽略的 `.java` 源文件，跳过字符串和注释。文档片段在文档审查时核对。修改检查器时运行
  `python3 -m unittest discover -s scripts -p test_check_no_records.py`。
- 新增及修改的 Java 代码使用完整花括号；null 判断用已 import 的 `Objects.isNull` / `Objects.nonNull`，参数校验可用
  `Objects.requireNonNull`；日志使用 SLF4J 与 Lombok `@Slf4j`，Bean 按实际需要使用 Lombok。
- 通用操作先查模块已有用法及实际依赖。Spring 模块优先已有 Spring 工具，纯 Java 模块优先已有 `StrKit`；核实字符串空值、空串和空白的语义。复用已有
  Jackson、Hutool、Commons 等能力；确需新增通用工具依赖时先评估 Hutool，不重复实现解析器或增加同名转调工具。
- Easy4J 组件只使用 `io.github.easy4j`，不引入 `com.github.hiwepy`。MyBatis-Plus 模块优先 Lambda API，复杂逻辑用 XML，不引入
  `JdbcTemplate`。
- Javadoc 保留 `doclint=all`，中文说明契约及复杂逻辑。历史格式问题、无关重构、全仓格式化不顺带处理。
- 分析与审查默认只读；实现任务持续完成已授权工作。不擅自创建或切换分支、安装升级工具、初始化迁移规格体系、覆盖他人修改或重写已推送历史。正常范围内的局部编辑不重复请求授权。
- 不在代码、文档、日志或命令输出中暴露凭据；Git 远端可能包含认证信息，只报告脱敏地址。与当前任务无关的环境或数据库信息不写入项目指南。

<a id="documentation-guide"></a>

## 8. 怎样结合 docs 和源码维护文档

| 要作的判断                               | 仓内依据                                                                                                                                                                                                                                                      | 如何使用                                                                                                                                                                   |
|------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 某项能力现属哪个工件，旧坐标是否还可接入 | [架构收敛设计](docs/architecture/architecture.md#architecture-convergence-20261118) · [三线实施计划 R00–R15](docs/superpowers/plans/2026-10-10-three-line-product-convergence.md#architecture-convergence-tasks-20261118) · [迁移说明](REFACTOR_MIGRATION.md) | 设计定义模块归属，R15 记录旧投影和 CQRS 构件退出，R14 跟踪整体验收。为新应用选坐标时核对当前线的模块 POM 和 BOM。                                                          |
| 当初如何决定分层、建模和多宿主策略       | [技术路线](docs/5、ddd4j-技术方案与路线.md) · [产品与版本规划](docs/6、ddd4j-产品与版本规划.md) · [领域模型](docs/7、ddd4j-领域模型设计.md) · [系统架构快照](docs/8、ddd4j-Architecture.zh_CN.md)                                                             | 这组文档标有 2026-09-24 的基线。例如，快照把运行时列为八项。本线 POM 聚合七个生产实现和一个 testkit，Javalin 的容器接线在 Guice。修改职责边界还应查对应 [ADR](docs/adr/)。 |
| 描述的是共同业务契约，还是某一条线的接入 | [CQRS/ES 基础契约](docs/cqrs-es-base-capabilities.md) · [Spring 三线门禁](docs/spring-version-alignment.md) · [JDK 17 依赖族](docs/dependency-family-alignment.md) · [1.0.x 差异](docs/1.0.x-module-differences.md)                                           | 业务契约可以跨线复用。Java 语法、Servlet API、BOM 顺序和适配器依赖取自目标分支的有效模型。                                                                                 |
| 一份既有报告能证明什么                   | [历史证据索引](docs/superpowers/historical-evidence-index.md) · [2.0.x 公开依赖遗留记录](docs/security/2.0.x-public-dependency-residuals.md)                                                                                                                  | 按报告记录的分支、提交和输入引用结论。漏洞快照将实际解析依赖和仅受 BOM 管理的坐标分开。说明新版本是否消除告警，需要将当前消费模块的解析结果与对应扫描对上。                |

文档随它描述的责任更新。改变支付幂等键时，行为要求归交易规格，实际端点与事务归样例指南，只有跨模块边界变化才改根指南。改变某个宿主的投影装配时，在该
runtime
指南写明启用条件、持久进度以及失败后如何恢复。涉及三线共同正文时，先查逐字比对的文件清单，再按已授权的分支同步。对应断言应能区分默认和可选装配，交付记录保留本次实际执行的验证范围。[变更规格与计划](docs/superpowers/) · [三线文档门禁清单](scripts/verify-three-line-product-docs.py)

- 文档、Javadoc 和交付说明中文优先；公开说明按需同步英文镜像。架构及复杂流程用 Mermaid 表达主体、调用、数据和失败路径，不仅堆文字。
- 独立可视化默认 HTML + SVG，放在 `html/{分类}/`；普通工程任务不强制绘图。白底、中文、圆角、自定义蓝绿橙配色，保持对比度；分层图默认左侧标层、右侧分组，间距按内容调整。
-
仅在绘图时参考 [架构图规则](draw_architecture_rules.mdc)、[Mermaid 规则](draw_mermaid_rules.mdc)、[思维导图规则](draw_mindmap_rules.mdc)
。Marked / Mermaid / SimpleMindMap 锁定所用版本并核实初始化；插件按需启用，不把历史 CDN 示例当作当前 API，`mindMapContainer`
不添加 Mermaid 类名。
