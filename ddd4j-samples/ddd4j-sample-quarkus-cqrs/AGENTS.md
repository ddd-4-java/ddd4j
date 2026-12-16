# ddd4j-sample-quarkus-cqrs

**在 Quarkus 中追踪一笔支付，先找 Arc 注入的总线和同一份
API。** [QuarkusCqrsApplication](src/main/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCqrsApplication.java)
启动容器，[CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/cqrs/adapter/web/resource/CatalogTradeResource.java)
用 `@Startup` 和 `@Singleton`
固定交易入口，继承 [CatalogCqrsResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogCqrsResource.java)
，挂载于 `/orders/catalog`。

## 建立调用关系

[CatalogCommandExecutor](src/main/java/io/ddd4j/sample/quarkus/cqrs/start/command/CatalogCommandExecutor.java) 取得
`catalog.jdbc.url`、`catalog.db.user`、`catalog.db.password` 与 CDI 领域发布器。构造时创建同步 API，`supportedCommands` 与
`execute`
委托同一个共享执行器。[QuarkusCommandBus](../../ddd4j-runtime/ddd4j-runtime-quarkus/src/main/java/io/ddd4j/quarkus/command/QuarkusCommandBus.java)
收集执行器并建立委派总线。[CatalogConfiguration](src/main/java/io/ddd4j/sample/quarkus/cqrs/start/config/CatalogConfiguration.java)
的生产方法用 `executor.api()` 与注入的 `CommandBus`
创建 [CatalogCqrs](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java)。

```mermaid
flowchart TD
    A["JAX-RS 支付方法"] --> B["QuarkusCommandBus"] --> C["CDI CatalogCommandExecutor"] --> D["Panache 事务与订单锁"] --> E["CDI 观察支付事件"]
    F["POST projections/orders/{code}"] --> G["读取已提交订单"] --> H["资源持有的快照"]
    I["GET orders/{code}"] --> H
```

## 部署到测试库前核对

| 条件             | 核实位置                                                                                                                                                                                                                                                                                                                |
|------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 同一个库         | [application.properties](src/main/resources/application.properties) 中 Agroal 与初始化参数都取相同连接。默认端口 8080，测试端口动态分配                                                                                                                                                                                 |
| 实体与行仓储可见 | [PanacheTradeSession](../ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/PanacheTradeSession.java) 从 Arc 取增强后的行仓储，JTA 用新事务绑定商品和订单。测试通过 [CatalogDatabaseResource](src/test/java/io/ddd4j/sample/quarkus/cqrs/CatalogDatabaseResource.java) 提供 MySQL |
| 幂等缓存归属     | `CatalogConfiguration` 的 `@PostConstruct` 调用 `buildLocalIfAbsent`，有效期 300 秒。`@PreDestroy` 用 `unregisterLocalIfOwned` 释放自己持有的缓存                                                                                                                                                                       |

## 把事件和读侧分开观察

在同一 `X-Tenant-Id` 下建单，GET 尚未投影的订单会得到 404。支付带 `Idempotency-Key`，对 2500 分订单重复确认后，`PaidEvents`
只应留下一条同租户事件。再显式 POST 投影并检查成交分值和明细。切换租户查同号应不可见。

若总线实例的类型不对，先修正 CDI 发现。若提交失败，检查 JTA、门店报价和数据库。若观察器已有结果而读侧没有，检查重建的资源实例和键。不要让
CDI 观察器自动改写本样例的快照。

## 在本模块验证

[QuarkusCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCatalogCqrsHttpTest.java)
将总线类型、支付事件数和投影结果放在同一次真实容器验收中。支付缓存与订单快照使用不同对象，不能通过清缓存修复重建失败。

| 观察结果                                 | 代码中的断言                                                                                                                                                                    |
|------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生分派、CDI 事件与四表事务及快照的衔接 | [QuarkusCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCatalogCqrsHttpTest.java) · `nativeCommandBusAndCdiEventJoinFourTableTransactionAndSnapshotView` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。运行打包生成的应用，保留整个
`quarkus-app` 目录。

```sh
module=ddd4j-samples/ddd4j-sample-quarkus-cqrs
./mvnw -pl "$module" -am verify
java -jar "$module/target/quarkus-app/quarkus-run.jar"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```
