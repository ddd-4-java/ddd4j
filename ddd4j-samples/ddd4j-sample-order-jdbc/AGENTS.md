# ddd4j-sample-order-jdbc

## 一个租户的 TradeSession 对应一笔数据库事务

[CatalogDatabase.open](src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java) 返回
`TradeSession.Transactions`。其 `execute` 为本次工作打开不自动提交的 MyBatis
会话，并向回调提供持有该会话与租户的 [MybatisRepositories](src/main/java/io/ddd4j/sample/order/infrastructure/persistence/MybatisRepositories.java)
。应用的 [CatalogService.change](../ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java)
在这份会话内锁单、更新并取回结果。父订单、明细与 SKU 的读取和写入必须沿用这笔事务和同一租户。

锁定哪张表、如何从多行恢复聚合及条件中是否仍有租户，都可在映射 SQL
中定位。[CatalogMapper.xml](src/main/resources/io/ddd4j/sample/order/infrastructure/persistence/CatalogMapper.xml)[TradeOrder.restore](../ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)
从已有记录恢复订单，读取旧订单不应产生下单事件。

先由 CatalogDatabase 建立 MyBatis 会话并将租户传入仓储，仓储把四表 PO 恢复成聚合。改字段时从 XML 的 resultMap、写 SQL 一直对照到
PO 和构造入参。重复 SKU 需要让父商品一起回滚。带锁 JOIN 在真实 MySQL 验证。

字段映射在 [CatalogMapper.xml](src/main/resources/io/ddd4j/sample/order/infrastructure/persistence/CatalogMapper.xml)
。四表定义在 [V1_0_0__catalog_trade.sql](src/main/resources/db/catalog-trade/V1_0_0__catalog_trade.sql)。

首次启动经 MyBatis ScriptRunner 执行原始 DDL，在内存中把 CREATE TABLE 转成 CREATE TABLE IF NOT
EXISTS，按脚本顺序补齐缺表。这个入口不会升级已经存在的表。写入使用 openSession (false)，业务回调成功后才 commit。租户条件由
Mapper SQL 显式绑定。

## 按改动定位源码

| 源码入口                                                                                                       | 维护时关注的行为                                                                          |
|----------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------|
| [CatalogDatabase](src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java)                     | 从事务回调进入 SqlSession，跟踪仓储操作与最终提交。失败时用独立连接观察回滚后的四表状态。 |
| [CatalogMapper](src/main/java/io/ddd4j/sample/order/infrastructure/persistence/CatalogMapper.java)             | 从 Mapper 方法的参数和返回对象追到 XML 的同名语句，核对标识、租户和锁定范围。             |
| [MybatisRepositories](src/main/java/io/ddd4j/sample/order/infrastructure/persistence/MybatisRepositories.java) | PO 与聚合之间的恢复在此衔接。调整列后同时核对读回的行项目、金额与主对象关系。             |

## 排查顺序

定位查询丢行时保留库中原始行、Mapper 返回 PO 及仓储恢复的聚合三层结果，以区分 SQL 过滤和对象装配。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                |
|----------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------|
| 交易事务结束时恢复外层租户 | [CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java) · `catalogTransactionScopesAndRestoresTenant` |

## 回归

优先运行 [CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java)
。这些用例位于 ddd4j-sample-order-start，从仓库根目录选择该模块。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am -Dtest=CatalogTradeTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。

运行 MySQL 示例时，由各个启动模块声明 Connector/J 的运行依赖。复用本 JDBC 模块的应用应自行选择并声明 MySQL 驱动。
