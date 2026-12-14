# ddd4j-sample-order-application

## 从事务里带走哪些结果，事件何时发出

[CatalogService.confirmPayment](src/main/java/io/ddd4j/sample/order/app/CatalogService.java)
校验命令中的租户、单号和金额，向 [TradeOrder.confirmPayment](../ddd4j-sample-order-domain/src/main/java/io/ddd4j/sample/order/domain/model/TradeOrder.java)
提供时钟时间。内部 `change` 使用 `TradeSession.Transactions`
取得租户会话，按单号锁定旧订单。聚合返回原对象时跳过更新和事件。产生新状态时保存订单并取走领域事件。事务回调结束后才逐条调用发布器。

数据库回滚时，应用尚未走到发布步骤。若发布器在事务已提交后报错，订单已经保存。[CatalogOrderView](src/main/java/io/ddd4j/sample/order/app/projection/CatalogOrderView.java)
表达的读模型与以上写事务分别维护。要改变可靠投递保证，需要在事务交接处设计，让业务写入与待投递记录在同一事务中落地。

```mermaid
sequenceDiagram
  participant C as CatalogService
  participant T as 租户事务
  participant A as TradeOrder
  participant P as 领域事件发布器
  C->>T: 按单号锁定订单
  T->>A: 确认付款
  alt 已确认且金额相同
    A-->>T: 原订单
    T-->>C: 无新事件
  else 首次合法付款
    A-->>T: 已确认订单和事件
    T-->>C: 保存并提交，返回事件
    C->>P: 发布已提交变更的事件
  else 状态或金额冲突
    A-->>T: TradeOrderStateConflict
    T-->>C: 事务失败
  end
```

place 在事务里读取商品并保存订单，事务成功返回后发布
TradeOrderPlaced。支付和状态变更先保存结果，再发布拉取的事件。重复确认支付走已有结果，不重复发布。投影重建按租户与订单串行，防止较早的读取最后发布并覆盖新快照。

实现入口见 [CatalogService](src/main/java/io/ddd4j/sample/order/app/CatalogService.java)、[CatalogOrderView](src/main/java/io/ddd4j/sample/order/app/projection/CatalogOrderView.java)。

## 按改动定位源码

| 源码入口                                                                                                                                                                                                                                                     | 维护时关注的行为                                                                   |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| [CatalogService](src/main/java/io/ddd4j/sample/order/app/CatalogService.java)                                                                                                                                                                                | 从应用操作追到事务、聚合读取和仓储写入。检查异常时记录本次操作涉及哪些聚合。       |
| [CatalogCommands](src/main/java/io/ddd4j/sample/order/app/executor/CatalogCommands.java)                                                                                                                                                                     | 写请求的数据形态由命令约定。调整字段时，同时看调用端如何构造和应用服务如何消费。   |
| [TradeOrderIntegrationEventMapper](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/integration/TradeOrderIntegrationEventMapper.java) | 领域事件对外暴露时在这里映射。改变集成事件载荷先核对事件类型、标识和下游读取字段。 |

## 排查顺序

查询返回的视图和写入聚合的状态分别定位。只有写路径成功还不足以确定读模型的更新时间。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                              |
|----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 交易事务结束时恢复外层租户 | [CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java) · `catalogTransactionScopesAndRestoresTenant`               |
| 拒绝其他租户的聚合子项     | [CatalogArchitectureTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java) · `aggregatesRejectChildrenFromAnotherTenant` |

## 回归

优先运行 [CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java)、[CatalogArchitectureTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java)
。这些用例位于 ddd4j-sample-order-start，从仓库根目录选择该模块。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am -Dtest=CatalogTradeTest,CatalogArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。

## 商品和订单条件查询

`CatalogService.listGoods` 和 `listOrders` 接受各自的框架 Query
子类。传入租户和可选业务编号，用聚合属性引用设置比较、模糊匹配、集合、空值条件及多列升降序。相同排序键再按主键升序排列。单笔入口仍要求业务编号，并对额外筛选条件取交集。查询始终使用事务租户并排除逻辑删除记录。
