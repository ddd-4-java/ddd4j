# ddd4j-runtime-testkit

**[第九节「运行时目录标准」](#runtime-layout-standard)为强制标准。** 本模块遵守共享契约与夹具的目录规则。

[本模块回归入口](#module-verification) · [上级运行时指南](../AGENTS.md) · [仓库指南](../../AGENTS.md)

## 一、共享测试契约的架构定位与边界

跨容器的服务注册、就绪状态和 CQRS 测试契约。本模块向七个生产运行时提供共享契约、适配器和夹具。生产容器发现、资源所有权、事务代理及销毁顺序由相应实现的用例验证。不要在这里创建第八套生产接线。

按[三线兼容与依赖维护](../../AGENTS.md#dependency-guide)核对目标发行线的 JDK 和宿主
API。契约适配入口见 [RuntimeContractAdapter](src/main/java/io/ddd4j/runtime/testkit/RuntimeContractAdapter.java)
，依赖与作用域见[模块 POM](pom.xml)。共享断言描述可观察的结果，具体容器初始化由消费方负责。

```mermaid
flowchart TB
    App["七种运行时的测试适配"] --> Entry["RuntimeContract 与 CqrsRuntimeContract"]
    Entry --> Basic["服务注册、请求覆盖与关闭"]
    Entry --> Projection["命令路由、位置读写与启停"]
    Basic --> Core["共享行为断言"]
    Projection --> Core
```

### 把宿主的原生生命周期接到同一组断言

[RuntimeContractAdapter](src/main/java/io/ddd4j/runtime/testkit/RuntimeContractAdapter.java)
将一个真实宿主的启动、服务访问、就绪状态和关闭函数映射到 [RuntimeContract](src/main/java/io/ddd4j/runtime/testkit/RuntimeContract.java)。[AbstractRuntimeContractTest.shouldRegisterServicesAndCleanThemOnClose](src/main/java/io/ddd4j/runtime/testkit/AbstractRuntimeContractTest.java)
用该契约启动宿主，核对可见服务及请求级覆盖，再关闭并检查清理。新增 runtime 时应把这些函数接到真实的装配入口，否则断言只能覆盖测试替身。

命令和投影有专门的 [CqrsRuntimeContract](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/main/java/io/ddd4j/runtime/testkit/CqrsRuntimeContract.java)
，暴露总线、视图管理器、调度器和检查点仓储。例如 [GuiceRuntimeContractTest](../ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/GuiceRuntimeContractTest.java)
把真实 Injector 接到这组断言。这个模块拥有共同的可观察行为。Bean 如何发现、调度器由谁创建以及关闭时哪些容器引用要释放，仍需在相应
runtime 的契约适配器中表达。

## 二、本模块源码与变更入口

源码根包为 [io.ddd4j.runtime.testkit](src/main/java/io/ddd4j/runtime/testkit/)。公共契约会随测试工件发布，修改签名时需要同时查找派生用例。

| 修改范围   | 源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                           | 先确认的行为                                       |
|------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------|
| 运行时契约 | [RuntimeContract](src/main/java/io/ddd4j/runtime/testkit/RuntimeContract.java)、[AbstractRuntimeContractTest](src/main/java/io/ddd4j/runtime/testkit/AbstractRuntimeContractTest.java)                                                                                                                                                                                                                                                             | 检查启动、服务注册、请求覆盖和关闭                 |
| 服务适配   | [RuntimeContractAdapter](src/main/java/io/ddd4j/runtime/testkit/RuntimeContractAdapter.java)                                                                                                                                                                                                                                                                                                                                                       | 核实服务快照、启动与关闭调用和就绪回调             |
| CQRS 契约  | [CqrsRuntimeContract](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/main/java/io/ddd4j/runtime/testkit/CqrsRuntimeContract.java)、[AbstractCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/main/java/io/ddd4j/runtime/testkit/AbstractCqrsRuntimeContractTest.java) | 核实命令、位置仓储和启停的共同断言                 |
| 可复用夹具 | [RuntimeFixtures](src/main/java/io/ddd4j/runtime/testkit/RuntimeFixtures.java)                                                                                                                                                                                                                                                                                                                                                                     | 维护稳定的服务键、主体与国际化请求数据、就绪贡献者 |

## 三、服务快照与请求级覆盖

[RuntimeFixtures](src/main/java/io/ddd4j/runtime/testkit/RuntimeFixtures.java)
维护四个稳定的服务键。检查注册表时同时核对键和类型，每个键都要覆盖请求级代理优先于基础服务的场景。

| 服务键                   | 服务类型               | 关注点                               |
|--------------------------|------------------------|--------------------------------------|
| `DOMAIN_EVENT_PUBLISHER` | `DomainEventPublisher` | 发布器与本次运行时绑定一致           |
| `SUBJECT_PROVIDER`       | `SubjectProvider`      | 请求主体覆盖与清理                   |
| `I18N_PROVIDER`          | `I18nProvider`         | 请求语言、消息参数及未命中时原键返回 |
| `COMMAND_BUS`            | `CommandBus`           | 取到当前运行时登记的命令入口         |

`RuntimeContractAdapter` 接收的映射必须形成不可修改的快照，拒绝空键和空值。验证快照时同时改变原映射并尝试修改返回值，避免把只读视图误当成快照。

## 四、共享测试契约的装配入口与生命周期

基础契约由 [AbstractRuntimeContractTest](src/main/java/io/ddd4j/runtime/testkit/AbstractRuntimeContractTest.java) 的
`createRuntime()`
接收消费方的适配对象。[RuntimeContractAdapter](src/main/java/io/ddd4j/runtime/testkit/RuntimeContractAdapter.java)
连接启动、服务快照、就绪报告与关闭。服务注册表交给消费方的是不可修改的快照。调整夹具后核对服务键、请求级覆盖、关闭清理和就绪状态。

CQRS
契约由 [AbstractCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/main/java/io/ddd4j/runtime/testkit/AbstractCqrsRuntimeContractTest.java)
的 `createContract()`
接收具体实现。命令、检查点和启停断言共用，各容器负责提供可执行的适配对象。通过 [RuntimeFixtures](src/main/java/io/ddd4j/runtime/testkit/RuntimeFixtures.java)
复用夹具，保留清理路径。

`AbstractRuntimeContractTest` 在每个用例前后清空 `ThreadContext` 和 `BaseContext`。用例内连续调用两次 `start()`
，确认注册与就绪，再为每种服务注入请求级代理，验证 `Contexts.get(...)` 优先取得该代理。关闭后检查线程资源及各服务的登记已清理。用例内的关闭断言不能被清场钩子代替。

## 五、投影位置与启停断言

`AbstractCqrsRuntimeContractTest` 覆盖位置写入、读回、覆盖更新以及启动和停止后的状态。此处使用的共享夹具不能证明真实数据库事务、跨进程协调或重启续读。独立消费者需显式声明实际的事件来源和位置存储。

相关实现见 [CqrsRuntimeContract](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/main/java/io/ddd4j/runtime/testkit/CqrsRuntimeContract.java)、[AbstractCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/main/java/io/ddd4j/runtime/testkit/AbstractCqrsRuntimeContractTest.java)、[RuntimeFixtures](src/main/java/io/ddd4j/runtime/testkit/RuntimeFixtures.java)。

```mermaid
flowchart TB
    A["使用方实现 createContract"] --> B["建立当前用例的 CqrsRuntimeContract"]
    B --> C["写入并读回位置，再覆盖原位置"]
    C --> D["验证启动及停止后的运行状态"]
    D --> E["关闭契约并释放本次用例的资源"]
    E -.-> F["具体存储的事务与重启恢复交给使用方验证"]
```

写入、读回、覆盖更新与运行状态是独立断言。位置覆盖失败时先检查消费方提供的仓储和测试数据是否隔离。不要通过共享可变位置或默认返回成功掩盖真实接入问题。

## 六、就绪报告与贡献者夹具

`RuntimeContractAdapter` 对外暴露就绪报告。调整夹具时核对稳定的服务键与 readiness
列表，保留不可修改的服务注册快照。原生健康检查名称和对外输出由对应容器用例核实。

`RuntimeFixtures` 提供的贡献者集合须稳定且不可修改。检查注册表快照与就绪报告时区分两者来源。原生端点的注册名、状态码和异常脱敏留在消费方的集成用例中。

## 七、命令契约与失败场景

共享 CQRS 契约分别检查两种命令精确命中各自执行器、未注册命令和空命令。代理事务和容器替代 Bean 的选择由使用方验证。

命令 A 与 B 的断言要能识别错误分派，不能只判断调用成功。变更执行器夹具后核对命中标志与输入数据，确保相邻用例没有共享调用状态。

## 八、目录归属、待治理事项与兼容边界

- 共享契约保留在 `io.ddd4j.runtime.testkit`。`src/main/java` 提供其他模块共用的契约与夹具，`src/test/java` 验证 testkit
  本身。
- 生产运行时的六目录规则用于判断被测模块的职责归属，不要求 testkit 拥有这些目录。容器的生产初始化逻辑由消费方负责。
- `convergence-consumers` 保留七种独立消费路径。Guice 对应 `javalin`，消费端使用 Javalin Web 时显式声明相关依赖。

共享契约变更需检查实现方、派生测试与独立消费 POM。对特定容器才成立的行为留在对应模块的用例中。

<a id="runtime-layout-standard"></a>

## 九、运行时目录标准（强制）

### 9.1 共享测试模块目录

```text
src/
├── main/java/io/ddd4j/runtime/testkit/
│   ├── RuntimeContract.java              运行时契约
│   ├── RuntimeContractAdapter.java       生命周期与服务适配
│   ├── AbstractRuntimeContractTest.java  通用服务断言
│   ├── CqrsRuntimeContract.java          CQRS 契约
│   ├── AbstractCqrsRuntimeContractTest.java
│   └── RuntimeFixtures.java              共享夹具
└── test/
    ├── java/io/ddd4j/runtime/testkit/     testkit 自身回归
    └── resources/convergence-consumers/  独立消费者工程
```

### 9.2 九条执行规则

1. **共享契约留在主源码。** 使用方需要继承的抽象用例随工件提供，不能因类名以 Test 结尾而移入测试源码。
2. **包名与物理路径一致。** 保留 `io.ddd4j.runtime.testkit`，不复制生产运行时的六目录模板。
3. **自身回归与消费方契约分开。** 适配器和夹具自身的行为在 `src/test/java` 验证，容器绑定由消费方提供。
4. **禁止用占位实现满足契约。** 断言必须能观察实际注册、路由、位置或启停结果。
5. **复用已有夹具。** 新增服务键前先核对 `RuntimeFixtures` 与公开 SPI，避免维护第二套键名和默认值。
6. **公共业务算法留在内核。** 共享用例检查可观察的输入输出，不在测试适配器中重写命令路由和投影算法。
7. **独立消费工程声明真实依赖。** 位置存储和事件来源由消费工程选择，不将所有可选实现加入 testkit 的传递依赖。
8. **管理好测试资源。** 每个用例创建自己的契约实例，关闭本次资源并恢复上下文。不能让清场动作掩盖运行时遗漏的清理。
9. **持续检查消费者兼容性。** 改动公开契约后同时核对派生用例与独立消费者，保留所有已覆盖的接入路径。

### 9.3 兼容路径与迁移约束

修改 `createRuntime()`、`createContract()`
、服务键或夹具签名前先定位全部实现方。同步调整导入、派生测试及独立消费工程，保留请求级覆盖、不可变快照和异常路径的断言。生产模块的目录要求见[上级第九节](../AGENTS.md#runtime-layout-standard)。

## 十、本模块验证与回归入口

审查时确认新增实现符合第九节、公共能力没有重复实现、实际注册与启停路径保留原有行为。变更公开依赖时检查隔离仓库中的独立消费
POM，避免 reactor 测试类路径掩盖缺失依赖。变更共享契约后检查七种实现的派生用例，不能只验证 testkit 自身。

<a id="module-verification"></a>

### 10.1 按影响范围选择用例

| 变更范围 | 用例入口                                                                                                                                                                                                                     | 需要验证的行为                     |
|----------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------|
| 适配器   | [RuntimeContractAdapterTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/java/io/ddd4j/runtime/testkit/RuntimeContractAdapterTest.java)   | 不可修改的快照、空键及空值拒绝     |
| 通用夹具 | [RuntimeFixturesContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/java/io/ddd4j/runtime/testkit/RuntimeFixturesContractTest.java) | 四个服务键及就绪贡献者集合的稳定性 |

### 10.2 独立消费工程

[消费夹具说明](src/test/resources/convergence-consumers/README.md)列出了隔离仓库的使用方式。变更公开依赖后，核对实际受影响的消费工程及其派生用例。

| 消费方     | 独立 POM                                                                                                                                                                                            | CQRS 契约入口                                                                                                                                                                                                                                     |
|------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Spring     | [spring](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/spring/new/pom.xml)         | [SpringCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/projection/SpringCqrsRuntimeContractTest.java)                 |
| Quarkus    | [quarkus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/quarkus/new/pom.xml)       | [QuarkusCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/io/ddd4j/quarkus/projection/QuarkusCqrsRuntimeContractTest.java)             |
| Guice      | [javalin](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/javalin/new/pom.xml)       | [GuiceCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/test/java/io/ddd4j/guice/projection/GuiceCqrsRuntimeContractTest.java)                     |
| Micronaut  | [micronaut](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/micronaut/new/pom.xml)   | [MicronautCqrsRuntimeContractTest](../ddd4j-runtime-micronaut/src/test/java/io/ddd4j/micronaut/projection/MicronautCqrsRuntimeContractTest.java)                                                                                                  |
| Vert.x     | [vertx](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/vertx/new/pom.xml)           | [VertxCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-vertx/src/test/java/io/ddd4j/vertx/projection/VertxCqrsRuntimeContractTest.java)                     |
| Helidon    | [helidon](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/helidon/new/pom.xml)       | [HelidonCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-helidon/src/test/java/io/ddd4j/helidon/projection/HelidonCqrsRuntimeContractTest.java)             |
| Dropwizard | [dropwizard](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-testkit/src/test/resources/convergence-consumers/dropwizard/new/pom.xml) | [DropwizardCqrsRuntimeContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/test/java/io/ddd4j/dropwizard/projection/DropwizardCqrsRuntimeContractTest.java) |

### 10.3 验证命令

从仓库根目录执行。纯文档变更核对内容、相对链接和 `git diff --check`。变更夹具或契约时先执行本模块定向回归，再检查模块和受影响的消费者。

```sh
./mvnw -pl ddd4j-runtime/ddd4j-runtime-testkit -am -Dtest=RuntimeContractAdapterTest,RuntimeFixturesContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-runtime/ddd4j-runtime-testkit -am verify
```
