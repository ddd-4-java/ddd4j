# ddd4j-sample-dropwizard-cqrs

**由 `DropwizardCqrsApplication.run` 组装命令总线和交易 API。** 资源接收已装配的 `CatalogCqrs`
。集成测试要经过原生服务器，以覆盖应用实例参与总线创建的路径。

## 从 YAML 到 Jersey 单例

[dropwizard-cqrs.yml](src/main/resources/dropwizard-cqrs.yml) 设置应用端口 8088、管理端口 8089。使用 Dropwizard 的
`server`
启动参数，向应用端口发请求。[DropwizardCqrsConfiguration](src/main/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCqrsConfiguration.java)
持有数据库选项。`catalogJdbcUrl` 为空白时走环境变量，显式配置时把
URL、用户和密码一起传入 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)。

[DropwizardCqrsApplication](src/main/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCqrsApplication.java) 在
`initialize` 安装 DDD4J Bundle，传入监听器集合与国际化提供器。Web Bundle 关闭默认认证和 Web 幂等功能。`run` 配置访问日志后建立交易
API，并注册 [CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/cqrs/adapter/web/resource/CatalogTradeResource.java)
。测试通过接收监听器的构造器记录事件。

在 `run` 中，先将 `CatalogCqrs.executor(api)`
交给 [DropwizardCommandBus](../../ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/command/DropwizardCommandBus.java)
的 `create` 方法，再将 `CatalogRuntime.cqrs(api, commands)` 的结果传入资源。资源不再自行创建数据库连接或总线。

## 写入之后为什么仍要投影

```mermaid
flowchart TD
    A["Jersey 资源持有 CatalogCqrs"] --> B["命令经 DropwizardCommandBus 分派"] --> C["MybatisTradeSession 提交"] --> D["监听器收到已支付事件"]
    A --> E["POST 显式投影"] --> F["从四表读回并缓存"]
    A --> G["GET 查询"] --> F
```

资源持有 [CatalogCqrs](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java)
，HTTP
方法继承 [CatalogCqrsResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogCqrsResource.java)
。在 `/orders/catalog` 下先以同租户建档和下单。即使 Web 幂等功能关闭，`POST /orders/catalog/orders/T001/payment` 仍要求
`Idempotency-Key`。原键同额重试只返回首次确认结果，换键或改金额返回
409。[MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)
提交成功后监听器才收到变更，读取路径仍需显式重建。

## 识别错误来源

重启后先 GET 订单应为 404，再 POST `/orders/catalog/projections/orders/T001` 并 GET 验证。第一次 404
能证明新资源没有沿用旧内存快照。若重建后仍无数据，核对服务是否连接到同一数据库、请求是否携带同一 `X-Tenant-Id`
。若只有事件次数不对，核对构造应用时传入的监听器集合。

## 在本模块验证

[DropwizardCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCatalogCqrsHttpTest.java) 用
`before` 和 `after` 启停两个应用，检查重复支付仅产生一次同租户事件，并从 MySQL 重建读模型。

| 观察结果                      | 代码中的断言                                                                                                                                                          |
|-------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后从 MySQL 重建已支付订单 | [DropwizardCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCatalogCqrsHttpTest.java) · `nativeServerRebuildsPaidOrderFromMySqlOnRestart` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-dropwizard-cqrs
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.dropwizard.cqrs.DropwizardCqrsApplication \
    server "$module/src/main/resources/dropwizard-cqrs.yml"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```
