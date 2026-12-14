# ddd4j-parent

## 哪些工程真正继承这套构建默认值

[样例聚合 POM](../ddd4j-samples/pom.xml) 将本模块声明为
parent，本模块又继承 [ddd4j-dependencies](../ddd4j-dependencies/pom.xml)
。因此样例子工程沿继承链取得编译、测试插件等默认配置与依赖管理。作为对照，[Core POM](../ddd4j-core/pom.xml) 的直接 parent 是
dependencies。改本 parent 的插件配置，不能据项目都在同一 reactor 就推断 Core 会受影响。

追一次构建差异时，先从目标 POM 的 `parent` 和实际激活的 profile 出发，再看 [本 POM](pom.xml) 的插件声明、生命周期绑定与
`pluginManagement`。消费应用只 import BOM 时得到管理坐标。要传递插件执行，需要一条真实的 Maven 继承路径。

## 区分构建继承与依赖管理

| 要改变的行为              | 检查位置                                                                  | 下游能观察到的结果                         |
|---------------------------|---------------------------------------------------------------------------|--------------------------------------------|
| 编译语言级别或字节码目标  | compiler 配置、`java.version` 及 enforcer 的 JDK 条件                     | 实际参与编译的子工程使用的目标与可运行 JDK |
| 测试发现、过滤或执行参数  | Surefire 的管理配置与实际启用的插件                                       | 消费工程的 effective POM、测试选择和参数   |
| 源码包、主 JAR 或发布动作 | build/plugins 及对应 execution、phase                                     | 生命周期中实际执行的目标、生成的工件       |
| 第三方库版本              | 继承的 [ddd4j-dependencies](../ddd4j-dependencies/AGENTS.md) 及下游管理项 | 目标子工程最终解析的依赖版本               |

修改构建默认值前，选一个实际继承此 parent 的工程，对照它自己的 profile 和插件覆盖。仅
import [ddd4j-bom](../ddd4j-bom/AGENTS.md) 的工程消费的是管理坐标，不会因此继承本 parent 的插件执行。

## 验证

再在实际继承本 parent 的工程执行 help:effective-pom。比较目标插件的 execution、phase 和最终依赖 scope，确认改动到达了预期消费方。

```sh
./mvnw -f ddd4j-parent/pom.xml help:effective-pom
```
