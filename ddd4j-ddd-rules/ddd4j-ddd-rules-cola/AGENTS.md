# ddd4j-ddd-rules-cola

## 从订单示例追到 COLA 规则

COLA
示例把应用命令执行、查询和基础设施适配分开。这个工件检查目录和字节码中的边界，给采用这种架构的工程一个可复用的判定方法。[CatalogArchitectureTest](../../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java)
是仓库内的消费入口，可以从实际导入的交易应用类理解规则应该命中谁。

[ColaArchitectureChecker.check](src/main/java/io/ddd4j/ddd/cola/checker/ColaArchitectureChecker.java) 先检查基础包和必需目录，
`checkApplicationLayerStructure` 还会判断已有的 application 目录中是否有 executor、query、service
任一子包。随后才对导入的类型应用规则。[ColaDDDLayerRules.repositoryImplInAdapter](src/main/java/io/ddd4j/ddd/cola/rules/ColaDDDLayerRules.java)
定义 COLA 仓储实现的包约束。处理“换个包就通过”的报告时，要看类型是否仍在导入范围内，而不只比较目录名。

修改 app/application、domain、adapter 或 infrastructure 匹配条件时，应以真实交易包和有意越界的依赖补充验证。验收要能指出越界的依赖。一个没有匹配到任何领域类的导入集合不能验证这项约束。

## 按改动定位源码

| 源码入口                                                                                        | 维护时关注的行为                                                                   |
|-------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| [ColaArchitectureChecker](src/main/java/io/ddd4j/ddd/cola/checker/ColaArchitectureChecker.java) | 从应用层结构检查入手。改诊断信息时保留具体缺失的层或目录，便于定位目标工程。       |
| [ColaDDDLayerRules](src/main/java/io/ddd4j/ddd/cola/rules/ColaDDDLayerRules.java)               | 仓储实现在适配层的约束由包匹配器表达。调整模式时同时检查合法实现和跨层引用的反例。 |

## 排查顺序

COLA 应用采用自己的分层命名。先按当前样例的包路径验证命中范围，再解释规则结果，不能用 Clean 模块的目录名推断违规。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                                                                                                                                                             |
|------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 目录诊断输出包含准确层级且无尾换行 | [ColaArchitectureStructureContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-ddd-rules/ddd4j-ddd-rules-cola/src/test/java/io/ddd4j/ddd/cola/ColaArchitectureStructureContractTest.java) · `expectedStructureHasExactTextWithoutTrailingLineBreak` |
| 拒绝其他租户的聚合子项             | [CatalogArchitectureTest](../../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java) · `aggregatesRejectChildrenFromAnotherTenant`                                                                                                               |

## 回归

优先运行 [ColaArchitectureSelfTest](src/test/java/io/ddd4j/ddd/cola/ColaArchitectureSelfTest.java)、[ColaArchitectureStructureContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-ddd-rules/ddd4j-ddd-rules-cola/src/test/java/io/ddd4j/ddd/cola/ColaArchitectureStructureContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-ddd-rules/ddd4j-ddd-rules-cola -am -Dtest=ColaArchitectureSelfTest,ColaArchitectureStructureContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-ddd-rules/ddd4j-ddd-rules-cola -am verify
```

共享示例的工件边界由 [CatalogArchitectureTest.java](../../ddd4j-samples/ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java)
执行。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am verify
```
