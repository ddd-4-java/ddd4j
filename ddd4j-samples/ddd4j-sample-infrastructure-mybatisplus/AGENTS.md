# ddd4j-sample-infrastructure-mybatisplus

## Guice 装配，Javalin 接收请求

[MybatisPlusTradeSession](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java) 创建
MyBatis-Plus 原生会话工厂，配置租户拦截器和审计填充。
每次 `execute` 取得自己的
SqlSession。构造 [MybatisPlusGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusGoodsSpuRepositoryImpl.java)
与 [MybatisPlusTradeOrderRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusTradeOrderRepositoryImpl.java)
时传入同一会话的主从 Mapper 和当前租户。不能把持有会话的仓储当成跨请求的 Guice 单例。

## 先选基础方法，再决定要不要加 SQL

[同步服务描述](src/main/resources/META-INF/services/io.ddd4j.sample.infrastructure.CatalogDatabase$Adapter) 指向本模块。会话工厂由
`MybatisConfiguration` 和 `MybatisSqlSessionFactoryBuilder` 构建，`Ddd4jMybatisConfigurer` 负责 `tenant_id` 拦截，
`AuditMetaObjectHandler` 通过全局配置接入。四个 PO 继承 `TenantAwareEntity`
，主键按表自增，例如 [TradeOrderPO](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/entity/TradeOrderPO.java) 的
`@TableId(type = IdType.AUTO)`。

| 场景               | 现成入口                                                                                                                                                                                                                                                       | 样例补充的内容                                                                                                           |
|--------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------|
| 普通主表 CRUD      | [GoodsSpuMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/mapper/GoodsSpuMapper.java) 和 [TradeOrderMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/mapper/TradeOrderMapper.java) 继承 `BaseMapper`                           | 用基础仓储的 `insertData`、`findById` 和 `findFirst`。常规筛选留在框架查询方法或 Lambda 条件中                           |
| 商品与规格         | [MybatisPlusGoodsSpuRepository](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/MybatisPlusGoodsSpuRepository.java)、[GoodsSkuMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/mapper/GoodsSkuMapper.java)                 | 主行和规格一起写入，规格按父键批量还原                                                                                   |
| 订单与成交明细     | [MybatisPlusTradeOrderRepository](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/MybatisPlusTradeOrderRepository.java)、[TradeOrderItemMapper](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/mapper/TradeOrderItemMapper.java) | `BaseRepositoryImpl<TradeOrderMapper, TradeOrder, TradeOrderPO, TradeOrderQuery, Long>` 处理主表，子表 Mapper 随会话传入 |
| 门店报价、持锁支付 | [GoodsSpuMapper.xml](src/main/resources/io/ddd4j/sample/infrastructure/mybatisplus/mapper/GoodsSpuMapper.xml)、[TradeOrderMapper.xml](src/main/resources/io/ddd4j/sample/infrastructure/mybatisplus/mapper/TradeOrderMapper.xml)                               | 联表、JSON 包含判断、共享锁和排他锁使用显式 SQL                                                                          |

## 一个方法何时还需要写实现

按单号读取只需要给父类一个 [TradeOrderQuery](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/query/TradeOrderQuery.java)
，空结果交给 HTTP 层按未找到处理。下面是仓储中的实际方法。

```java
@Override
public TradeOrder findByOrderNo(String orderNo) {
    return findFirst(new TradeOrderQuery(tenant, orderNo)).orElseThrow();
}
```

同样的短写法不能用于锁单。`lockByOrderNo` 要从当前 Mapper 调用 `FOR UPDATE`
语句。商品的 [MybatisPlusGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusGoodsSpuRepositoryImpl.java)
也保留了 `findOffer`，按门店和库存规则筛选后返回成交报价。

从 [TenantAwareEntity](../../ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/entity/TenantAwareEntity.java)
核对表字段策略，从 [MybatisAggregateRepository](../../ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/repository/MybatisAggregateRepository.java)
核对对外仓储能力。实现层的行操作沿 [BaseRepositoryImpl](../../ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/repository/impl/BaseRepositoryImpl.java)
追到主表 Mapper。

## 追踪一次下单

```mermaid
sequenceDiagram
    participant A as 应用回调
    participant G as 商品仓储
    participant O as 订单仓储
    participant S as 同一 SqlSession
    A->>G: findOffer
    G->>S: 查可售规格并持共享锁
    A->>O: save
    O->>S: insertData 获得主键
    O->>S: 按行插入成交快照
    alt 主表和子项均成功
        O->>S: 按主键重读并还原明细
        A->>S: 回调返回后由会话适配器提交
    else 任一行失败
        S-->>A: 异常退出，关闭未提交会话
    end
```

`offer` 把门店号转为 JSON 字符串与 `applicable_shop_ids` 比较。商品须上架，规格须为 `UNLIMITED`
且有售价，两行均可见。报价为空时先核对传入门店、租户和 JSON 类型。

[MybatisPlusTradeOrderRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusTradeOrderRepositoryImpl.java)
构造时设置 `Scope.SCOPED` 和主 Mapper。`findByOrderNo` 复用 `findFirst(new TradeOrderQuery(tenant, orderNo))`。需要改变状态时改走
`lockByOrderNo`。`updateTradeState` 只写当前订单的状态、实付与时间等列，受影响行数不为 1 时拒绝继续。读取一页订单时，
`convert`
收集所有主键交给 [TradeOrderItemMapper.xml](src/main/resources/io/ddd4j/sample/infrastructure/mybatisplus/mapper/TradeOrderItemMapper.xml)
，按订单与行号排序后分组恢复。

## 租户隔离为什么要用真实会话验收

明细 `children` 的 XML 可直接看到 `deleted` 和父键条件，还依赖当前会话的租户拦截。自定义锁单 SQL 自身包含租户条件。单独构造一个没有安装拦截器的
Mapper 无法证明真实行为。不要引入第二个数据源、独立 JDBC 调用或在循环里逐单查明细。

[JavalinEntryContractTest](../ddd4j-sample-javalin/src/test/java/io/ddd4j/sample/javalin/JavalinEntryContractTest.java)
验证共享仓储行为、重启读取及启动失败后的现场恢复。若重启后主行可见但明细丢失，沿
`copyFrom → details.insert → children → restore` 检查主键、会话与行号。用 Docker 从根目录运行。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-javalin -am verify
```

## 商品改价时怎样保留原规格

[MybatisPlusGoodsSpuRepositoryImpl](src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusGoodsSpuRepositoryImpl.java)
在 `replace`
中对照已锁定的商品和领域方法返回的结果。[SkuChanges](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/SkuChanges.java)
根据主键和归属识别新增、修改及移除项。主表沿用 `updateDataById`，`GoodsSpuMapper.xml` 中的 `lockByCode`
明确租户、编码和有效状态并持有写锁。租户插件与逻辑删除规则不能替代 SKU 的父商品校验。定向 `updateSku` 和 `removeSku`
都要核对影响行数，新增时只插入无主键的规格。

用两笔订单验证同一规格改价前后的成交快照。再提交含无效规格的整批调价，确认库中没有部分更新。删除商品后，原订单仍能查到成交明细。见[验收示例](../ddd4j-sample-spring/README.md#用同一规格验证新旧订单)。

## 批量写入和首次确认

`saveBatch`、`updateBatchById`、`insertOrUpdateBatch` 在当前手动事务逐个使用聚合写入，避免单表批量操作跳过规格或成交明细。既有商品的充血更新进入
`replace`，`lockByCode` 与 `lockChildren` 按明确的租户和父键获得最新数据，`requireCurrent`
拒绝旧快照。条件删除只作用于命中的商品及其规格。订单保留成交记录，通过取消业务操作变更状态。

锁单后 `updateTradeState(row, firstPayment)` 的 XML 仅在首次支付分支写入 `payment_key_hash`、`payment_confirmed_by` 和
`payment_confirmed_time`
。该分支检查原请求摘要为空，操作人和时间与当次更新审计一致。后续履约和取消保留支付审计，原键同金额重试返回确认时快照。旧数据的重放限制见[共享迁移约定](../ddd4j-sample-infrastructure-common/AGENTS.md#四表契约与同步入口)。
