# ddd4j-sample-order-start

## 选择数据库和发布器的最后一个公共入口

[CatalogRuntime.start](src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java) 接受数据源或连接参数，并允许宿主传入自己的
`DomainEventPublisher`
。由 [CatalogDatabase.open](../ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java)
产出事务端口。随后 [CatalogRuntime.assemble](src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java) 将事务端口、发布器和
UTC 时钟注入应用服务，最后返回可给各种 HTTP
宿主复用的 [CatalogApi](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)
。配置要在这里转成具体依赖，交易模型仍可完全不感知宿主。

[CatalogPaymentIdempotencyPolicy.handles](src/main/java/io/ddd4j/sample/order/start/CatalogPaymentIdempotencyPolicy.java)
将支付的 POST 路径选入幂等处理。[TradeEventLog.accept](src/main/java/io/ddd4j/sample/order/start/TradeEventLog.java)
展示宿主收到的领域事件。路由策略、事件观察与数据库提交各有不同的生效点，观察到控制台事件不能充当持久提交的凭据。

维护共享启动装配和四表跨层验收。新建实例后使用同一数据库恢复订单，从四表重新投影。检查租户、订单状态和原始成交价。目录与工件边界由
CatalogArchitectureTest 核对。

## 按改动定位源码

| 源码入口                                                                                                          | 维护时关注的行为                                                                                |
|-------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------|
| [CatalogRuntime](src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java)                                   | 从 start 或 assemble 对照应用服务、仓储和事件组件的实例，先确认测试和启动入口连接到哪一数据库。 |
| [CatalogPaymentIdempotencyPolicy](src/main/java/io/ddd4j/sample/order/start/CatalogPaymentIdempotencyPolicy.java) | 从支付请求的幂等键和已有结果判断重试是否会重复产生业务影响。                                    |
| [TradeEventLog](src/main/java/io/ddd4j/sample/order/start/TradeEventLog.java)                                     | 事件记录与订单状态分别核对，检查同一业务变化是否对应预期事件。                                  |

## 排查顺序

排查重启后的状态时保留启动配置、写入时租户和业务编号，再在重新装配的运行时读取同一订单。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                  |
|----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------|
| 交易事务结束时恢复外层租户 | [CatalogTradeTest](src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java) · `catalogTransactionScopesAndRestoresTenant`               |
| 拒绝其他租户的聚合子项     | [CatalogArchitectureTest](src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java) · `aggregatesRejectChildrenFromAnotherTenant` |

## 回归

优先运行 [CatalogTradeTest](src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java)、[CatalogArchitectureTest](src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am -Dtest=CatalogTradeTest,CatalogArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
