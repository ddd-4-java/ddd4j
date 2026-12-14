# ddd4j-ddd-rules-clean

## 检查的是消费应用的层间依赖

使用 Clean 分层的应用将领域模型和仓储端口放在内层，通过 infrastructure
实现存取。本工件供应用维护者检查这个边界。检查发生在消费工程的源码树和编译产物上，不介入应用处理请求的过程。

[CleanArchitectureChecker.check](src/main/java/io/ddd4j/ddd/clean/checker/CleanArchitectureChecker.java) 先把 sourceRoot
与应用基础包拼成目录，检查预期层是否存在，再导入编译类执行架构规则。[CleanDDDLayerRules.repositoryImplInInfrastructure](src/main/java/io/ddd4j/ddd/clean/rules/CleanDDDLayerRules.java)
关心仓储实现应处的位置。若基础包不存在，入口直接返回目录问题。若 ArchUnit 导入失败，checker
记录警告。因此目录符合约定时仍要确认类被导入，才能解释依赖方向的结果。

改变仓储包匹配器时，用真实的基础设施仓储和故意放错层的样例说明哪些类会被命中。把新的 DDD 业务操作写进领域或应用模块，规则工件只描述如何发现越界。

目录检查与类依赖检查各有入口。调整期望目录会改变缺层诊断的先后次序和输出文本。调整 ArchUnit
规则则需要编译后的类作输入。分别用目录结构断言和有违规依赖的夹具验收。

## 按改动定位源码

| 源码入口                                                                                           | 维护时关注的行为                                                                                             |
|----------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------|
| [CleanArchitectureChecker](src/main/java/io/ddd4j/ddd/clean/checker/CleanArchitectureChecker.java) | 目录扫描从必需层和包结构开始。目录缺失时，先确认扫描的应用根路径。                                           |
| [CleanDDDLayerRules](src/main/java/io/ddd4j/ddd/clean/rules/CleanDDDLayerRules.java)               | 编译类的依赖方向、仓储接口与实现的归属在 ArchUnit 规则中判断。改包匹配器时检查真实违反依赖方向的类能否命中。 |

## 排查顺序

将同一个违规示例分成两步检查。先确认目标类被导入，再确认规则报告依赖起点和终点，避免空扫描造成通过。

## 已有行为用例

| 要核对的行为           | 对应用例                                                                                                                                                                                                                                                                                                        |
|------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 目录诊断输出的最后一行 | [CleanArchitectureStructureContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-ddd-rules/ddd4j-ddd-rules-clean/src/test/java/io/ddd4j/ddd/clean/CleanArchitectureStructureContractTest.java) · `expectedStructureEndsAtLastDirectoryWithoutTrailingLineBreak` |

## 回归

优先运行 [CleanArchitectureSelfTest](src/test/java/io/ddd4j/ddd/clean/CleanArchitectureSelfTest.java)、[CleanArchitectureStructureContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-ddd-rules/ddd4j-ddd-rules-clean/src/test/java/io/ddd4j/ddd/clean/CleanArchitectureStructureContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-ddd-rules/ddd4j-ddd-rules-clean -am -Dtest=CleanArchitectureSelfTest,CleanArchitectureStructureContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-ddd-rules/ddd4j-ddd-rules-clean -am verify
```
