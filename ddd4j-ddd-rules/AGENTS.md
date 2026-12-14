# ddd4j-ddd-rules

## 这个模块守住哪条边界

订单应用服务可以调用订单聚合。假如领域接口反过来把应用服务声明为返回值，即使接口没有实现，编译后的方法签名也已经让领域层依赖了应用层。
`ddd4j-ddd-rules` 把这类依赖方向写成可复用的 ArchUnit 规则。规则库定义“哪一端可以依赖哪一端”，使用方决定导入哪些编译类、选用哪些规则，以及什么结果应让自己的构建失败。

父模块以 `pom` 聚合 Clean 和 COLA 两个规则工件。消费项目按自己的分层选择工件。仓库内有一个直接接入的业务样例，
`ddd4j-sample-order-start` 以 `test` 作用域引入 COLA。Clean 的直接用例在 Clean 规则模块内部。`ddd4j-bom`
管理两个工件的版本，业务测试仍需声明依赖并执行规则。[聚合 POM](pom.xml) · [订单启动模块 POM](../ddd4j-samples/ddd4j-sample-order-start/pom.xml#L28) · [DDD4J BOM](../ddd4j-bom/pom.xml#L39)

## Clean 和 COLA 分别约束哪些依赖

下表中的包名按 Java 包段匹配。例如 `..app..` 能匹配 `io.ddd4j.sample.order.app`。规则检查类型间的静态依赖，字段、方法签名和方法体引用都可能产生依赖。Maven
制品名本身不参与这些包谓词的判断。

| 检查对象                   | Clean                                                                                                                                                 | COLA                                                                                                                                                                          |
|----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 领域层对外层的依赖         | `domain` 禁止依赖 `controller`、`adapter`、`web`、`infrastructure`、`infras`。规则集合没有单列 `domain → app` 禁令。                                  | `DOMAIN_NOT_DEPEND_ON_ADAPTER` 禁止 `domain → adapter`。`DOMAIN_NOT_DEPEND_ON_APPLICATION` 同时禁止 `domain` 依赖 `app`、`application`、`client`、`infrastructure`、`start`。 |
| 领域层对框架的依赖         | 禁止引用 `org.springframework..`、`com.baomidou..`、`org.apache.ibatis..`。                                                                           | 覆盖 Clean 所列框架包，并覆盖 JPA、Hibernate、JAX-RS、Servlet、Vert.x、Javalin 和 Micronaut。JPA、JAX-RS、Servlet 同时覆盖 `javax` 和 `jakarta` 包。                          |
| DDD4J 服务定位与跨进程消息 | `domain` 禁止引用 `RepositoryRegistry`、`Contexts` 和 `io.ddd4j.mq.integration..`。应用服务显式注入业务端口，应用层与基础设施承担集成事件映射和发布。 | 三条领域规则按外层包和框架包匹配，未单列这三项 Clean 约束。                                                                                                                   |
| JUnit 基类追加的应用层约束 | `app` 和 `application` 都禁止依赖 `adapter`、`infrastructure`、`web`。                                                                                | `application` 禁止依赖 `adapter`。这里的**起点**只匹配 `application`，订单样例中的 `app` 是领域禁令覆盖的**目标**。                                                           |
| JUnit 基类追加的持久化约束 | `adapter.persistence` 下的非接口类型必须依赖 `domain.repository` 中的类型。                                                                           | 相同位置的非接口类型必须依赖 `domain.gateway` 中的类型。                                                                                                                      |

持久化规则使用 `dependOnClassesThat()`
。判断成立需要指向目标包内类型的依赖，方法参数、字段或实现接口都可能形成这条边。规则没有进一步要求目标类型必须是接口。[Clean 规则](ddd4j-ddd-rules-clean/src/main/java/io/ddd4j/ddd/clean/rules/CleanDDDLayerRules.java) · [Clean 测试基类](ddd4j-ddd-rules-clean/src/main/java/io/ddd4j/ddd/clean/test/CleanArchitectureTest.java) · [COLA 规则](ddd4j-ddd-rules-cola/src/main/java/io/ddd4j/ddd/cola/rules/ColaDDDLayerRules.java) · [COLA 测试基类](ddd4j-ddd-rules-cola/src/main/java/io/ddd4j/ddd/cola/test/ColaArchitectureTest.java)

两组规则还各有七个工厂方法。使用方传入自己实际使用的注解类型，工厂用 `areAnnotatedWith(...)` 选中类，检查这些类位于哪个包。包约束以源码中的谓词为准。

| 注解对应的职责               | Clean 允许的位置                      | COLA 允许的位置                                                                                                     |
|------------------------------|---------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| 领域实体、领域服务、领域网关 | `domain`                              | `domain`。`model`、`ability`、`gateway` 是可采用的子包，谓词只要求 `domain`。                                       |
| 应用服务                     | `app` 或 `application`                | `app` 或 `application`，包括其子包。                                                                                |
| 命令执行器、查询服务         | 两者均可位于 `app` 或 `application`。 | 使用 `app` 时，分别匹配 `app.executor`、`app.query`。使用 `application` 时，两条谓词都接受整个 `application` 包树。 |
| 仓储实现                     | `infrastructure` 或 `infras`          | `infrastructure.persistence` 或 `adapter.persistence`。                                                             |

## 订单样例怎样识别一条真实的反向依赖

反例在订单启动模块的 `src/test/java` 中。`InvalidDomainDependency` 位于 `io.ddd4j.sample.order.domain`，它声明
`CatalogService service()`。返回类型是订单应用模块 `io.ddd4j.sample.order.app`
下实际编排交易用例的类。这条依赖来自编译后的接口签名，无需实例化应用服务。[违规接口与方法](../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/domain/InvalidDomainDependency.java#L14) · [订单应用服务](../ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java#L28)

```mermaid
flowchart TD
    T["订单样例 · domainDependingOnAppIsRejected"] -->|"importClasses 只导入违规接口"| D["domain.InvalidDomainDependency"]
    D -->|"service() 的返回类型"| A["app.CatalogService"]
    T -->|"evaluate(classes)"| R["COLA · DOMAIN_NOT_DEPEND_ON_APPLICATION"]
    A -. "命中规则禁止的目标包 app" .-> R
    R -->|"EvaluationResult"| J["订单样例 · assertTrue(result.hasViolation())"]
```

1. **选定输入。** `CatalogArchitectureTest.domainDependingOnAppIsRejected()` 显式导入 `InvalidDomainDependency.class`
   。只需提供依赖的起点，ArchUnit
   即可从其方法签名读到目标类型。[导入反例](../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java#L56)
2. **匹配依赖。** `DOMAIN_NOT_DEPEND_ON_APPLICATION` 用 `noClasses().that().resideInAPackage("..domain..")` 选定禁止发起该依赖的类。
   `dependOnClassesThat().resideInAnyPackage(...)` 的目标清单显式包含 `"..app.."`，因此 `service()` 的返回类型命中规则。仅保留
   `"..application.."`
   就会漏掉订单样例。[规则谓词](ddd4j-ddd-rules-cola/src/main/java/io/ddd4j/ddd/cola/rules/ColaDDDLayerRules.java#L65)
3. **决定通过或失败。** 反例调用 `evaluate(classes)` 取得结果，第 60 行的 `assertTrue(result.hasViolation())` 要求它
   **出现违规**。若谓词漏掉 `app`
   ，失败点就在这行。这个断言检查是否有违规，没有匹配报错文案。[反例断言](../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java#L60)

同一个测试类另有生产代码门禁。`catalogProductionClassesRespectColaBoundaries()` 使用 `DoNotIncludeTests` 导入
`io.ddd4j.sample.order`，先断言 `TradeOrder`、`CatalogApi`、`CatalogDatabase`、`CatalogService` 均在输入中，再依次对适配层、应用层和框架三条领域禁令调用
`check(classes)`。生产依赖若越界，对应的 `check` 直接抛出 `AssertionError`
。启动模块能在测试类路径上看到多个订单制品，适合验证跨制品的层间关系。故意违规的接口只进入上一段的反例。[生产类导入与三个检查点](../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java#L39)

## 规则维护者和使用方各负责什么

- **修改依赖方向时，改规则定义。** `rules/` 持有可独立执行的 `ArchRule` 常量和注解工厂。涉及 Clean 服务定位或集成消息时，已有契约测试将
  `ServiceLocatorDomain`、`IntegrationEventDomain` 作为反例，将只依赖端口的 `PortDomain`
  作为正例。修改包谓词要同时保留“允许的依赖能通过”和“禁止的依赖确实被捕获”两种证据。[Clean 规则契约测试](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-ddd-rules/ddd4j-ddd-rules-clean/src/test/java/io/ddd4j/ddd/clean/CleanDDDLayerRulesContractTest.java)
- **选择规则、包根和失败点，由使用方负责。** 可以像订单样例一样直接调用常量，也可继承 `test/` 中随工件发布的 JUnit 基类。Clean
  基类声明八条、COLA 基类声明五条 `@ArchTest`，均允许 `allowEmptyShould(true)`
  。采用基类时应指定业务包根，并确认关键类型进入扫描范围。还需校验注解落包时，再用实际注解声明相应规则。仓内两个
  `ArchitectureSelfTest`
  各自扫描规则工件自身的生产包，业务包由各自的消费测试覆盖。[Clean 自检范围](ddd4j-ddd-rules-clean/src/test/java/io/ddd4j/ddd/clean/CleanArchitectureSelfTest.java) · [COLA 自检范围](ddd4j-ddd-rules-cola/src/test/java/io/ddd4j/ddd/cola/ColaArchitectureSelfTest.java)
- **诊断工程目录时，使用 `checker/`。** 两个 `check(sourceRoot)` 都按 `basePackage` 找到目录，检查 `domain`、`application`、
  `adapter`、`infrastructure` 四层。COLA 还要求 `application` 下至少有 `executor`、`query`、`service` 之一。随后尝试从
  `sourceRoot/../classes`
  （存在时）或原路径导入编译类，并排除测试。导入成功后只运行本组前三条领域禁令，以及构造器已指定的实体、领域服务、应用服务、仓储注解检查。规则抛出的断言被收集为字符串返回，调用方决定如何处理。导入为空或失败时可能只完成目录检查，空的违规清单不足以证明业务类已接受检查。[Clean 检查器](ddd4j-ddd-rules-clean/src/main/java/io/ddd4j/ddd/clean/checker/CleanArchitectureChecker.java#L152) · [COLA 检查器](ddd4j-ddd-rules-cola/src/main/java/io/ddd4j/ddd/cola/checker/ColaArchitectureChecker.java#L154)

## CI 实际覆盖到哪里

`verify-architecture.sh` 显式选择 Clean 和 COLA 两个叶子模块，用 Maven 的 `-am` 带上它们的上游依赖。该步骤覆盖规则模块自检、目录契约和
Clean 的依赖反例。订单启动模块是规则库的下游，它的 `CatalogArchitectureTest` 由工作流中另一个全仓 `clean test`
步骤纳入。查看门禁结果时，规则工件查前者，订单的实际分层查后者。[架构自检脚本](../scripts/verify-architecture.sh#L5) · [常规验证工作流](../.github/workflows/verify.yml#L94) · [候选发布工作流](../.github/workflows/release-candidate.yml#L66)

继续维护子模块时，Clean 的目录及契约用例见 [Clean 模块指南](ddd4j-ddd-rules-clean/AGENTS.md)，COLA
的目录及规则用例见 [COLA 模块指南](ddd4j-ddd-rules-cola/AGENTS.md)。
