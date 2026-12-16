# Vert.x 默认商品交易样例

Vert.x 在三条维护线均使用 [ddd4j-sample-infrastructure-r2dbc](../ddd4j-sample-infrastructure-r2dbc/AGENTS.md)
。普通、CQRS、Sa-Token、Shiro 四组入口采用相同的持久化实现。

按[运行时类路径构建说明](../README.md#启动默认订单示例)构建 `ddd4j-sample-vertx`。使用当前分支的 JDK 从生产运行时类路径启动
`io.ddd4j.sample.vertx.VertxOrderApplication`。默认监听 `127.0.0.1:8084`，可用 `-Dsample.port=...` 修改。

样例通过共享 DDL 补建专用 MySQL
库中缺少的四张表。应用随后提供商品、规格、订单及成交明细的读写示例。[商品交易的数据库配置、四个接口与验证命令](../README.md#启动默认订单示例)。

交易使用 R2DBC，Vert.x 通过 Future 接收提交结果。应用关闭时停止接纳新业务，等待已接纳的操作结束，包括客户端已经断开的请求，然后关闭
HTTP、运行时和 Vert.x。启动失败同样释放已创建的资源。
