# ddd4j-dependencies

## 同一个指标 API 为什么会被解析成两个版本

Micrometer 指标和 Tracing 发布于不同版本系列。[本 POM](pom.xml) 分别用 `micrometer.version` 导入 `micrometer-bom`、用
`micrometer-tracing.version` 导入 `micrometer-tracing-bom`。如果把同名版本属性跨系列复用，或让宿主框架 BOM
抢先管理同一坐标，下游声明即使没有显式版本也能拉到错误的组件组合。

从实际消费模块反向追踪直接声明与排除项，就能定位同一坐标的版本来自哪个显式管理项或导入 BOM。Netty
的两条兼容线同理，差别在于这里的目标是每个消费模块内部只解析一条线。各线 JDK 与 Spring
的适配结论取决于最终依赖图。[版本所有权策略](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/scripts/dependency-version-owners.policy) · [依赖族门禁](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/scripts/verify_dependency_family_alignment.py)

```mermaid
flowchart LR
  P["版本属性"] --> B["显式管理坐标 / 按序导入 BOM"]
  D["消费模块：声明与排除"] --> R["模块的解析结果"]
  B --> R
  R --> C["依赖族 CI 按具体模块检查"]
```

## 一次版本漂移如何定位

1. 从告警给出的 groupId、artifactId
   和受影响子模块开始。先查 [版本所有权策略](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/scripts/dependency-version-owners.policy)
   ，再查本 POM 的属性、显式管理项和 BOM 导入顺序。
2. 对照消费模块的直接依赖、exclusions 和它导入的平台。属性声明、有效 POM 中的管理结果、依赖树中实际使用的版本是三个不同观察点。
3. Micrometer 指标族使用 `micrometer.version`，Tracing 使用 `micrometer-tracing.version`。两个 BOM 按各自版本系列对齐。
4. Netty 默认线使用 `netty.version`，保留在 4.1 的消费路径使用 `netty-4_1.version`。同一模块的依赖树应只含一条 Netty
   核心组件线。独立版本系列的原生组件按策略单独判断。

## 依赖族检查怎样覆盖消费方

[依赖族 CI](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/.github/workflows/dependency-family-alignment.yml)
包含源码规则与实际解析检查。遇到失败时，先定位消费模块，再从 [依赖族检查器](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/scripts/verify_dependency_family_alignment.py)
确认比较的是属性、依赖树还是 JDK 字节码。

Spring
相关变更同时看 [Spring 版本门禁](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/.github/workflows/spring-version-alignment.yml)
。各线基线见[三线兼容与依赖维护](../AGENTS.md#dependency-guide)。多个模块使用同一属性名仍需核对最终解析结果。

## 验证

对照 scripts/dependency-version-owners.policy 检查版本所有权。运行当前版本线的依赖对齐检查后，再构建实际使用新 API 的模块。

```sh
python3 scripts/verify_dependency_property_layout.py ddd4j-dependencies/pom.xml
bash scripts/check-bom-alignment.sh
```
