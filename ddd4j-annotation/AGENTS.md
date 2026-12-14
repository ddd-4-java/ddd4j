# ddd4j-annotation

## 领域标记如何到达持久化层

业务模型有时需要说明“这个属性映射到哪个持久化字段”，但声明模型的模块未必知道应用最后选择 JPA 还是
MyBatis。把标记放在这个独立工件，业务类只需引用注解。决定何时读取、怎样解释它的是相应消费方。

以 [DomainField](src/main/java/io/ddd4j/annotation/orm/DomainField.java) 为例，Core
的 [DomainModelInfo](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/metadata/DomainModelInfo.java)
在构造字段元数据时读取注解，结合显式列名、PO 字段名或默认映射建立查询所需的信息。仓储在处理属性引用时才使用映射。若两个后端都从同一属性得到错误的字段名，先看标记及
Core 元数据。只有某个后端生成错误 SQL，则去该后端查条件翻译。

[ApiIdempotent](src/main/java/io/ddd4j/annotation/api/ApiIdempotent.java)
代表另一类契约。端点作者声明键、有效期、重试与释放选项。修改默认值会影响省略该属性的已有声明。真正获取锁、处理重试或释放资源的代码属于读取该标记的适配器。维护时把“注解可以表达什么”与“某个运行时实现了什么”分别核实。

维护请求幂等注解时，把已有调用方省略注解参数的写法也作为输入。改变默认值会改变已有端点。改变保留策略会影响运行时读取。新增领域标记保持纯
Java，框架对标记的解释放在适配层。

## 按改动定位源码

| 源码入口                                                                  | 维护时关注的行为                                                                                             |
|---------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------|
| [ApiIdempotent](src/main/java/io/ddd4j/annotation/api/ApiIdempotent.java) | 调整幂等键的组成时，分别看显式表达式和方法参数参与计算的配置。新增注解属性要为已有标注方式保留可用的默认值。 |
| [BusinessType](src/main/java/io/ddd4j/annotation/BusinessType.java)       | 业务操作类型会随日志采集传给消费者。改枚举前查使用方如何保存和展示这个值。                                   |

## 排查顺序

注解的默认值是运行时读取的输入。改声明后，应沿实际读取它的切面或拦截器核对参数单位、重试次数和释放时机。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                |
|------------------------------|-------------------------------------------------------------------------------------------------------------------------|
| 未显式填写注解属性时的默认值 | [ApiIdempotentTest](src/test/java/io/ddd4j/annotation/api/ApiIdempotentTest.java) · `defaults_shouldHaveExpectedValues` |

## 回归

优先运行 [ApiIdempotentTest](src/test/java/io/ddd4j/annotation/api/ApiIdempotentTest.java)、[AnnotationIndependenceTest](src/test/java/io/ddd4j/annotation/arch/AnnotationIndependenceTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-annotation -am -Dtest=ApiIdempotentTest,AnnotationIndependenceTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-annotation -am verify
```
