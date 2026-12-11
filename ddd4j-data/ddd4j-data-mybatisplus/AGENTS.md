# ddd4j-data-mybatisplus

## SQL 执行前与结果返回后分别能做什么

[Ddd4jMybatisConfigurer.build](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurer.java) 把核心租户上下文和数据权限接到 Plus 插件链。`dataScope` 与 `dataPermission` 提供同一个数据权限插槽，配置器拒绝同时指定。其后还安装乐观锁、整表写入保护、分页及按需启用的字段保护。需要改可见范围时，先确定应该改变权限谓词还是调用方提供的上下文。

结果集返回后，`QueryResultCallbackInterceptor` 把结果交给 [AggregateQueryResultFiller.fill](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatis/repository/AggregateQueryResultFiller.java)。它从查询结果收集聚合，查找匹配的批量填充处理器并回填。这个时机已经得到查询结果。扩展关联信息的回填应复用这条链，修改 SQL 的职责留在对应的前置拦截器。

在已有 BaseMapper 和拦截器链内维护数据访问，单表条件沿用 Lambda，复杂查询进入 XML。线程池复用时覆盖成功和异常两种退出，下一任务都应读到自己的租户。并发测试使用同一个 delegate，能捕获每次新建对象测不到的串租户问题。

实现入口见 [Ddd4jMybatisConfigurer](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatis/config/Ddd4jMybatisConfigurer.java)、[Ddd4jTenantContext](src/main/java/io/ddd4j/data/mybatis/context/Ddd4jTenantContext.java)。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [AggregateBatchFillHandler](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatis/repository/AggregateBatchFillHandler.java) | 批量填充时沿主记录标识追到关联结果。核对空结果、重复键及一批包含多个聚合的情况。 |
| [AggregateQueryResultFiller](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatis/repository/AggregateQueryResultFiller.java) | 先定位查询返回的对象形态，再检查填充逻辑是否覆盖该结果形态及其子记录。 |

## 排查顺序

处理数据范围问题时区分查询条件生效与查询后填充。记录原 SQL 的结果集及填充后的对象，可以缩小改动位置。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 其他线程尝试关闭时保留原租户与作用域 | [Ddd4jTenantContextConcurrencyTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantContextConcurrencyTest.java) · `rejectsForeignThreadCloseWithoutChangingEitherTenantOrConsumingScope` |
| 嵌套作用域恢复租户并保留请求数据 | [Ddd4jTenantRequestContextContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantRequestContextContractTest.java) · `sharesTenantAndRestoresNestedScopesWithoutClearingRequestData` |

## 回归

优先运行 [Ddd4jTenantContextConcurrencyTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantContextConcurrencyTest.java)、[Ddd4jTenantRequestContextContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatis/context/Ddd4jTenantRequestContextContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-mybatisplus -am -Dtest=Ddd4jTenantContextConcurrencyTest,Ddd4jTenantRequestContextContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-mybatisplus -am verify
```
