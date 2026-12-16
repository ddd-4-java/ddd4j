# ddd4j-sample-micronaut-cqrs

**排查这组样例时，找到执行器构造时用的数据源，再追踪读取快照的控制器。** [MicronautCqrsApplication](src/main/java/io/ddd4j/sample/micronaut/cqrs/MicronautCqrsApplication.java)
启动 Micronaut，[application.yml](src/main/resources/application.yml) 定义应用名。测试可使用随机端口，启动日志中的实际监听地址优先。

## Bean 创建顺序与责任

| 对象                                                                                                                                 | 它持有什么                                                                                                                                                                                                                                                    | 改动时保持什么                                                                                                                         |
|--------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------|
| [CatalogCommandExecutor](src/main/java/io/ddd4j/sample/micronaut/cqrs/start/command/CatalogCommandExecutor.java)                     | `@Singleton`，注入 `catalog.jdbc.url`、`catalog.db.user`、`catalog.db.password` 以及领域发布器                                                                                                                                                                | [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java) 创建 API，`api()` 取回同一实例 |
| [MicronautCommandBus](../../ddd4j-runtime/ddd4j-runtime-micronaut/src/main/java/io/ddd4j/micronaut/command/MicronautCommandBus.java) | 构造时从 `BeanContext` 收集执行器，经注册表交给基础总线                                                                                                                                                                                                       | 容器只应提供一个业务 `CommandBus`。排查未匹配命令时核对实际类型和 `supportedCommands`                                                  |
| [CatalogTradeController](src/main/java/io/ddd4j/sample/micronaut/cqrs/adapter/web/controller/CatalogTradeController.java)            | `@Context` 控制器直接注入 [CatalogConfiguration](src/main/java/io/ddd4j/sample/micronaut/cqrs/start/config/CatalogConfiguration.java) 装配的 [CatalogCqrs](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java) | 路由共享同一视图。`@ExecuteOn(TaskExecutors.BLOCKING)` 保持同步 MyBatis 调用离开事件循环                                               |

## 如何验证读到的属于哪一版订单

```mermaid
flowchart TD
    A["POST orders/{orderNo}/payment"] --> B["MicronautCommandBus"] --> C["CatalogCommandExecutor"] --> D["MyBatis 会话提交"]
    E["POST projections/orders/{code}"] --> F["从同一库取当前版本"] --> G["替换租户内快照"]
    H["GET orders/{code}"] --> G
```

所有相对路径都在 `/orders/catalog` 下。请求带 `X-Tenant-Id`。创建总额 2500 分的订单后，显式重建一次。支付方法把幂等键、租户、路径单号和正文交给
`catalog.confirmPayment`。先传 2499 分应为 409，传 2500 分后才成功。已确认的原键同额重试不能多发事件。

[MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)
完成提交后，普通商品可直接查到，订单 GET
只读 [CatalogOrderView](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/CatalogOrderView.java)。再次请求
`project` 才把付款状态放进读模型。重新创建 Micronaut 上下文只保留数据库事实，要用原租户和单号重建。

## 变更边界

改路由参数或返回 JSON，在控制器保持 `Reply` 状态与正文。改命令支持，在共享执行器和本模块委派处核对。若重建后仍是旧订单，比较执行器实际解析的
JDBC 参数、交易租户与当前应用实例。不要再创建一个独立读库来掩盖配置差异。

## 在本模块验证

[MicronautCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/micronaut/cqrs/MicronautCatalogCqrsHttpTest.java)
同时核对总线数量与具体类型、支付冲突、事件和重新打开应用后的投影。

| 观察结果                           | 代码中的断言                                                                                                                                                                    |
|------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 支付提交后从四表重建重新打开的视图 | [MicronautCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/micronaut/cqrs/MicronautCatalogCqrsHttpTest.java) · `nativeBusCommitsPaymentAndReopenedViewRebuildsFromFourTables` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-micronaut-cqrs
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.micronaut.cqrs.MicronautCqrsApplication
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```
