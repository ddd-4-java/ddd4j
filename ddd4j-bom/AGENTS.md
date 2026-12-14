# ddd4j-bom

## 消费者引入某个 DDD4J 工件时发生什么

应用可以先用 `import` 引入[本 BOM](pom.xml)，再在自己的 `dependencies` 中声明所需的 `io.ddd4j` 工件。例如需要命令模型与
Spring 容器适配的应用可选 Core 和 Spring runtime，版本由 BOM 中对应坐标管理。BOM 解决“一组发布工件按哪条版本线组合”，实际进入
classpath 的模块仍由应用声明及其传递依赖决定。

增加可发布模块时，将模块登记在父聚合 POM 中以参加构建，并在本 BOM
管理其对外发布坐标，让消费方按统一版本引用它。[对齐脚本](../scripts/check-bom-alignment.sh) 对照 reactor 与 BOM
的坐标集合。第三方平台版本、插件继承分别由 [dependencies](../ddd4j-dependencies/AGENTS.md)
和 [parent](../ddd4j-parent/AGENTS.md) 说明。

## 新工件如何进入消费方

1. 从 [根 reactor](../pom.xml) 追到登记该工件的聚合模块，确认 Maven 能找到它，以及这个工件需要对外发布。
2. 在本模块的 `dependencyManagement` 检查对外坐标、类型和 `${revision}`。聚合 POM、可部署 JAR 与内部测试夹具按实际发布规则区分。
3. 在消费模型中使用 `type=pom`、`scope=import` 导入 BOM，再声明需要的 DDD4J 依赖。导入管理版本本身不会把业务 JAR 加入
   classpath。

## 缺少版本或版本错误

- 新模块能单独构建、消费方仍报缺版本时，对照 [工件完整性检查](../scripts/check-bom-alignment.sh) 中的 reactor 遍历、发布排除项和
  BOM 坐标集合。
- 坐标存在但第三方组件落到另一版本时，追到 [第三方版本管理](../ddd4j-dependencies/AGENTS.md) 以及消费方同坐标的管理项。
- 判断对外可用性要看消费方解析出的版本和工件类型。只看本 POM 中出现了 artifactId 无法确认发布内容。

## 验证

检查现有条目的 groupId、artifactId 和 ${revision}。在消费工程中省略目标工件版本并执行 dependency:tree，核对解析出的本线工件。

```sh
bash scripts/check-bom-alignment.sh
```
