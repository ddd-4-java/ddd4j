# ddd4j-sample-bootstrap

**宿主从这里装配交易入口、演示账户和认证后端。**
宿主提供配置和生命周期。读 [CatalogRuntime](src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
时先选出符合资源归属的入口，再决定由谁释放它。

若尚未确定宿主应该依赖哪个持久化实现，先查[交易适配器选择表](../README.md#在-20x-选择持久化实现)。

## 如何装配共享授权数据

[RbacConfig](src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java)
只向传入的仓储写样例数据，或为本次启动创建新仓储。按宿主选择一组，不把不同的演示账户叠加到一个容器。

| 入口                                            | 初始化方法       | 生命周期归属                                                                                                                                                                                                                                         |
|-------------------------------------------------|------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Javalin Sa-Token                                | `initRbacData`   | Guice 提供仓储，用户与角色按 ID 关联。                                                                                                                                                                                                               |
| Javalin Shiro                                   | `initSeedData`   | 登录名即用户 ID，角色编码和直接权限可以共存。                                                                                                                                                                                                        |
| Quarkus 两种鉴权                                | `reset`          | 宿主的 `RbacLifecycle` 管理生产方法和启动事件，仓储跟随应用。                                                                                                                                                                                        |
| Spring MVC 两种鉴权                             | `springAccounts` | [Sa-Token 根容器](../ddd4j-sample-spring-satoken/src/main/webapp/WEB-INF/applicationContext.xml) 为写入者直接授权。[Shiro 根容器](../ddd4j-sample-spring-shiro/src/main/webapp/WEB-INF/applicationContext.xml) 通过角色授权并让 Realm 提供角色编码。 |
| Dropwizard、Helidon、Micronaut、Vert.x 两种鉴权 | `tradeAccounts`  | 每次生成一套可写、只读账户。[SaTokenSession](src/main/java/io/ddd4j/sample/bootstrap/auth/SaTokenSession.java) 按所有权恢复 SDK 组件，[TradeRealm](src/main/java/io/ddd4j/sample/bootstrap/auth/TradeRealm.java) 向 Shiro 提供身份与权限。           |

[ShiroRequestScope](src/main/java/io/ddd4j/sample/bootstrap/auth/ShiroRequestScope.java) 保存 Dropwizard 和 Vert.x
的线程绑定，关闭请求时恢复。[ShiroSession](src/main/java/io/ddd4j/sample/bootstrap/auth/ShiroSession.java)
持有应用级管理器，应用关闭时才销毁。Helidon、Micronaut 由容器管理相应的生命周期。Spring 过滤器由各 WAR
自行管理，两个应用使用相同登录名时也不共享账户或会话。后端以 `provided` 声明，普通宿主无须安装登录组件。

## XML 宿主如何共享资源

四个 WAR 的根容器导入 [spring-trade.xml](src/main/resources/ddd4j-sample/spring-trade.xml)。这里创建 `tradeTransactions`、
`tradeClock` 和 `catalogCache`，发布器与应用服务由各 WAR 的 `applicationContext.xml` 绑定。普通、Sa-Token、Shiro 直接注入服务。CQRS
用 `CatalogRuntime.fromService` 把同一个服务交给总线和读模型，避免重复创建事务工厂和重复关闭。退出时根容器关闭服务和当前
WAR 拥有的缓存。

鉴权 XML 额外调用 `springMembers` 生成账号与门店、数字操作人 ID 的绑定。`springAccounts`
管理凭证和角色权限。租户选择需要同时符合成员关系，外部传入的用户头不能改写审计身份。

## 已经持有什么资源

| 入口                                        | 适用场景                                                                                                                         | 调用者的责任                                                                              |
|---------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------|
| `start()` 或 `start(publisher)`             | 从环境启动独立进程                                                                                                               | 准备 `CATALOG_JDBC_URL`、`CATALOG_DB_USER` 和 `CATALOG_DB_PASSWORD`，缺失或空白时直接失败 |
| `start(url, username, password, publisher)` | 宿主已有配置绑定                                                                                                                 | 指向专用 MySQL 库。可以省略最后的发布器                                                   |
| `start(source, publisher)`                  | 容器已经拥有 `DataSource`                                                                                                        | 将数据源交给样例使用，保持连接池生命周期独立。也能省略发布器                              |
| `assemble(transactions, publisher)`         | 已拥有 [TradeSession](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/TradeSession.java) 的事务端口 | 事先完成数据库和仓储装配。这条路径直接创建应用服务，跳过提供者发现和建表                  |

例如在短生命周期调用中，用已有数据源验证一条订单是否能被读回。服务进程应把同一实例交给路由，并在停止接收请求后关闭。

```java
try (CatalogApi api = CatalogRuntime.start(source, publisher)) {
    Reply reply = api.order(tenant, orderNo);
    return reply.getStatus();
}
```

## 从启动跟到关闭

```mermaid
flowchart LR
    E["环境、连接参数或 DataSource"] --> D["CatalogDatabase.open"]
    D -->|没有或多个同步实现| F["初始化前失败"]
    D -->|唯一提供者| T["四表初始化与 Transactions"]
    T --> A["assemble"]
    S["已有 Transactions"] --> A
    A --> C["CatalogService 与 UTC 时钟"]
    C --> H["CatalogApi"]
    H -->|close| X["关闭服务及事务资源"]
```

1. 从[模块 POM](pom.xml) 核对依赖范围。原生 MyBatis
   在这里仅作测试提供者。业务宿主要在自己的运行类路径选择唯一同步实现并提供驱动。[CatalogDatabase](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)
   负责解析提供者和初始化四表。
2. `assemble` 为 [CatalogService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) 传入
   `Clock.systemUTC()`
   和发布器，然后装配命令执行器、命令总线和查询总线，传给 [CatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)
   。未指定发布器时调用领域事件的 `publish()`。[TradeEventLog](src/main/java/io/ddd4j/sample/bootstrap/TradeEventLog.java)
   只观察事件，不能据日志判断订单是否提交。
3. `api.close()` 顺次委托给服务和事务端口。已经进入主机关闭流程时不要为清理再调用一次 `start`
   。响应式宿主将交易会话和发布器交给 [ReactiveCatalogRuntime](src/main/java/io/ddd4j/sample/bootstrap/ReactiveCatalogRuntime.java)
   装配 [ReactiveCatalogApi](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)。

## 宿主何时需要 CQRS

`CatalogRuntime.cqrs(api, commands)` 给当前应用绑定单独的订单视图和投影查询总线。宿主向自己的命令总线注册同一 API
的执行器。普通入口与投影重建都通过 `CatalogApi.readCommittedOrder` 访问已提交数据。由 `CatalogRuntime.cqrs`
创建视图并绑定读回调，CQRS 查询只读快照。响应式入口由 `ReactiveCatalogRuntime.start` 接收会话，`cqrs` 接收总线工厂，保持执行与订阅分离。

## 支付重试与重启是两种问题

[CatalogPaymentIdempotencyPolicy](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/idempotency/CatalogPaymentIdempotencyPolicy.java)
的 `handles` 仅判断方法和路径。它匹配以 `/api/orders/{单号}/payment` 或 `/orders/catalog/orders/{单号}/payment` 结尾的
POST，允许上层路径前缀。额外尾斜杠不满足当前正则。键是否存在由 HTTP
端点检查，首次结果通过订单的三项支付凭据和成交明细恢复。履约或取消后重启，使用原键和金额仍可重放。不同请求键返回
409。详见[支付迁移说明](../README.md#payment-receipt)。

重启验证应保留原数据库、租户和单号。第一次启动下单后关闭 API，第二次启动直接查订单、对照原价和明细。若使用
CQRS，再显式重建内存投影。另起一个空库测不到恢复能力。

## 这里还承担哪些下游验收

本模块只在测试作用域引入 MyBatis 和 R2DBC。生产宿主自行选择实现。用 `reactiveAndBlockingPathsShareBusinessLayers`
检查同步与响应式入口实际加载的制品，避免把应用服务和 HTTP 类重新带入存储模块。

- [R2dbcCatalogTest](src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java) 从响应式 API 进入真实
  MySQL，验证租户隔离、并发支付、失败回滚与事务内取消。

- [CatalogTradeTest](src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 覆盖建表、重复规格回滚、
  `catalogTransactionScopesAndRestoresTenant`、`startupAndRestartPreserveTenantScopedOrderSnapshots` 和支付后事件失败。
- [CatalogPaymentIdempotencyPolicyTest](src/test/java/io/ddd4j/sample/CatalogPaymentIdempotencyPolicyTest.java) 的
  `onlyCatalogPaymentPostsUseOrderSnapshots` 固定匹配范围。
- [CatalogArchitectureTest](src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java) 对生产包执行 COLA
  分层检查，并显式导入 [InvalidDomainDependency](src/test/java/io/ddd4j/sample/domain/InvalidDomainDependency.java)
  验证领域依赖应用层会被拒绝。`jdbcAndHttpAreDistinctArtifacts` 保护工件边界，`restoredAggregateOwnsItsItemCollection`
  保护聚合恢复。

从根目录用 [本线 JDK](../README.md#runtime-lines) 和 Docker 执行。保留 MySQL 用例的实际执行数与跳过数。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-bootstrap -am verify
```
