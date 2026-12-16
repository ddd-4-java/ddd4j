# Micronaut 默认商品交易样例

Micronaut 在三条维护线均使用 [ddd4j-sample-infrastructure-mybatis](../ddd4j-sample-infrastructure-mybatis/AGENTS.md)
。普通、CQRS、Sa-Token、Shiro 四组入口采用相同的持久化实现。

按本线 JDK 和 Maven Wrapper 使用[默认订单示例构建说明](../README.md#启动默认订单示例)，运行
`io.ddd4j.sample.micronaut.MicronautOrderApplication`。默认端口为 `8083`，可用 `--micronaut.server.port=...` 覆盖。

样例通过共享 DDL 补建专用 MySQL
库中缺少的四张表。应用随后提供商品、规格、订单及成交明细的读写示例。[商品交易的数据库配置、四个接口与验证命令](../README.md#启动默认订单示例)。
