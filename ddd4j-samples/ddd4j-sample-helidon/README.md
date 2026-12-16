# Helidon 默认商品交易样例

Helidon MP 在三条维护线均使用 [ddd4j-sample-infrastructure-jpa](../ddd4j-sample-infrastructure-jpa/AGENTS.md)
。普通、CQRS、Sa-Token、Shiro 四组入口采用相同的持久化实现。

使用当前分支的 JDK，按[运行时类路径构建说明](../README.md#启动默认订单示例)构建 `ddd4j-sample-helidon`。从生产运行时类路径启动
`io.ddd4j.sample.helidon.HelidonOrderApplication`。默认端口为 `8080`，可用 `-Dserver.port=...` 修改。

样例通过共享 DDL 补建专用 MySQL
库中缺少的四张表。应用随后提供商品、规格、订单及成交明细的读写示例。[商品交易的数据库配置、四个接口与验证命令](../README.md#启动默认订单示例)。
