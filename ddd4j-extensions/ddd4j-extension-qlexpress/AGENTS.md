# ddd4j-extension-qlexpress

## 谁能配置表达式，谁消费一次执行结果

[QLExpressEngineBuilder.build](src/main/java/io/ddd4j/extension/qlexpress/QLExpressEngineBuilder.java)
根据内置函数、私有访问选项、安全策略及自定义函数创建 [DefaultQLExpressEngine](src/main/java/io/ddd4j/extension/qlexpress/runtime/DefaultQLExpressEngine.java)
。函数注册会改变后续求值可见的函数集合。应用组装阶段适合固定这些配置。请求处理时只需提供表达式、变量和本次执行选项。输入校验复用 [StrKit](../../ddd4j-kit/src/main/java/io/ddd4j/kit/lang/StrKit.java)
，实际求值交给 QLExpress 的 runner。

同一段表达式有不同的调用契约。[DefaultQLExpressEngine.execute](src/main/java/io/ddd4j/extension/qlexpress/runtime/DefaultQLExpressEngine.java)
会将执行错误传给调用方，[DefaultQLExpressEngine.executeSafely](src/main/java/io/ddd4j/extension/qlexpress/runtime/DefaultQLExpressEngine.java)
将错误变成结果，`validate` 用于校验表达式。业务方要决定错误是配置缺陷还是可显示的验证结果，规则内容与业务处置均不属于表达式引擎适配层。

调用者取得表达式计算值。调整执行包装时保持该返回类型，并检查原生 attachments 和执行选项是否继续传入引擎。默认内建函数的注册与用户追加函数要能共存。

实现入口见 [QLExpressEngine](src/main/java/io/ddd4j/extension/qlexpress/QLExpressEngine.java)、[QLExpressEngineBuilder](src/main/java/io/ddd4j/extension/qlexpress/QLExpressEngineBuilder.java)。

## 按改动定位源码

| 源码入口                                                                                                 | 维护时关注的行为                                                             |
|----------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------|
| [QLExpressEngineBuilder](src/main/java/io/ddd4j/extension/qlexpress/QLExpressEngineBuilder.java)         | 从构建参数定位引擎配置和函数注册，区分创建引擎时的设置与每次执行传入的变量。 |
| [DefaultQLExpressEngine](src/main/java/io/ddd4j/extension/qlexpress/runtime/DefaultQLExpressEngine.java) | 沿表达式求值入口核对变量绑定、返回值和错误如何暴露给调用者。                 |
| [FunctionArguments](src/main/java/io/ddd4j/extension/qlexpress/function/FunctionArguments.java)          | 函数执行异常时先看实际位置参数及类型转换，尤其是缺失参数和空值。             |

## 排查顺序

分别保留表达式文本、执行变量、自定义函数和预期的错误结果。仅验证语法通过无法确认实际求值语义。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                                                                                                                                                                       |
|----------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 默认引擎可调用内置函数           | [QLExpressEngineTest](src/test/java/io/ddd4j/extension/qlexpress/QLExpressEngineTest.java) · `builtInFunctionsShouldBeAvailableByDefault`                                                                                                                                                                                      |
| 原生附加值在不可变快照中保留空值 | [QLExpressExecutionOptionsContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-extensions/ddd4j-extension-qlexpress/src/test/java/io/ddd4j/extension/qlexpress/model/QLExpressExecutionOptionsContractTest.java) · `nativeAttachmentsPreserveNullValuesInAnImmutableSnapshot` |

## 回归

优先运行 [QLExpressEngineTest](src/test/java/io/ddd4j/extension/qlexpress/QLExpressEngineTest.java)、[QLExpressExecutionOptionsContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-extensions/ddd4j-extension-qlexpress/src/test/java/io/ddd4j/extension/qlexpress/model/QLExpressExecutionOptionsContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-extensions/ddd4j-extension-qlexpress -am -Dtest=QLExpressEngineTest,QLExpressExecutionOptionsContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-extensions/ddd4j-extension-qlexpress -am verify
```
