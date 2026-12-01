# ddd4j-runtime

容器注册、启动、停止及调度属于本组。公共行为由 runtime-testkit 提供断言；容器发现、资源所有权和销毁顺序要在目标框架验证。Javalin 使用 Guice 接线。

## 按变更选择模块

| 工件 | 修改范围 |
|---|---|
| [ddd4j-runtime-testkit](ddd4j-runtime-testkit/AGENTS.md) | 跨容器的服务注册、就绪状态和 CQRS 测试契约 |
| [ddd4j-runtime-spring](ddd4j-runtime-spring/AGENTS.md) | Spring Bean 发现、命令事务与投影调度 |
| [ddd4j-runtime-quarkus](ddd4j-runtime-quarkus/AGENTS.md) | Quarkus CDI 命令路由与上下文生命周期 |
| [ddd4j-runtime-guice](ddd4j-runtime-guice/AGENTS.md) | Guice 绑定、可选能力与 Javalin 运行时接线 |
| [ddd4j-runtime-micronaut](ddd4j-runtime-micronaut/AGENTS.md) | Micronaut Bean 工厂、投影调度及启停 |
| [ddd4j-runtime-vertx](ddd4j-runtime-vertx/AGENTS.md) | Vert.x EventBus 的本地分发、命令和投影生命周期 |
| [ddd4j-runtime-helidon](ddd4j-runtime-helidon/AGENTS.md) | Helidon MP 的 CDI 扩展、配置与显式投影 |
| [ddd4j-runtime-dropwizard](ddd4j-runtime-dropwizard/AGENTS.md) | Dropwizard Bundle 的资源注册、就绪检查与关闭 |
| [ddd4j-runtime-support](ddd4j-runtime-support/AGENTS.md) | 维护运行时就绪检查注册表。注册和清理必须保持贡献者归属；改动快照或聚合方式时，应观察多个贡献者组合后的就绪结果。 |

七种运行时按同一职责划分目录：`command` 放命令分派，`event` 放事件发布、处理器注册与消息 Codec，`projection` 放投影管理器及装配工厂，`scheduler` 放调度器，`i18n` 放消息提供器的适配或装配，`subject` 放主体提供器的适配或装配。`repository` 放已有的检查点存储适配，`health` 放已有的原生健康检查。Micronaut、Helidon、Vert.x、Dropwizard 直接接收存储 SPI，不为目录对称补建仓储。

七个生产运行时分别提供 `i18n/<框架>I18nProvider` 和 `subject/<框架>SubjectProvider`。标准资源包 `i18n/messages` 按请求语言查找，参数采用 printf 格式；Spring 和 Micronaut 还支持各自容器的消息源。找不到翻译时返回原键。主体优先取当前请求的认证身份，再从容器或启动入口配置的后端取得。Micronaut、Helidon、Vert.x 和 Dropwizard 的默认启动入口保留内存认证能力；应用配置的认证提供器优先。

Config、Module、Factory、Extension、Bundle、Runtime 等框架入口保留原接入方式，已有注解细分、JPA/legacy 和 Javalin 专属子包保持职责边界。包迁移需同步生产与测试源码、消费者 import、显式扫描、反射类名及 SPI 资源；配置键不随包名修改。外部应用更新引用后重新编译，不承诺旧包二进制兼容。执行 `python3 -m unittest scripts/test_runtime_package_layout.py` 检查七种运行时的职责归属、物理目录、旧包残留和空职责目录。

## 验证范围

从仓库根目录执行整组验证时使用下列命令。只改一个实现时，进入该模块指引选择对应的行为测试。

```sh
./mvnw -pl ddd4j-runtime -am verify
```
