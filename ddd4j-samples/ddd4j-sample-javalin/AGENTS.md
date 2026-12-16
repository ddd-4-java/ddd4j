# ddd4j-sample-javalin

**先看 [JavalinSample](src/main/java/io/ddd4j/sample/javalin/JavalinSample.java) 选择的启动重载。** `demoAuth` 控制演示身份和
Web
认证。两个重载都注册 [CatalogTradeRoutes](src/main/java/io/ddd4j/sample/javalin/adapter/web/route/CatalogTradeRoutes.java)，
`/api/goods` 和 `/api/orders` 使用同一套持久化交易。

## 默认进程和嵌入调用

| 调用                             | 认证和启动资源                                                                                                                                   | 使用场景                                    |
|----------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------|
| `main → startBasic(port)`        | 读取 `sample.port`，默认 7000，显式关闭认证                                                                                                      | 匿名验证四表交易，仍需 MySQL                |
| `start(port)`                    | 创建内存主体，授予 `order:read` 和 `order:write`，使用默认 Web 配置                                                                              | 在当前进程演示凭据和请求身份                |
| `start(port, catalog, demoAuth)` | 调用方指定 [CatalogEndpoints](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java) 和认证开关 | 让不同实例使用同一测试库，端口 0 由系统分配 |

```java
try (JavalinSample.JavalinApplication instance =
        JavalinSample.start(0, catalog, false)) {
    int port = instance.app().port();
    // 在作用域内向实际端口发出请求
}
```

[GoodsController](src/main/java/io/ddd4j/sample/javalin/adapter/web/controller/GoodsController.java)、[GoodsApplicationService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/goods/GoodsApplicationService.java)
和 [InMemoryGoodsSpuRepository](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/goods/InMemoryGoodsSpuRepository.java)
另有独立组件测试。当前交易启动代码只向 `apiBuilder` 注册 `CatalogTradeRoutes`，打开 `demoAuth`
不会让交易记录进入内存仓储。排查重启丢单先确认请求确实打到了此入口。

## 从 Context 追到主从 Mapper

```mermaid
flowchart TD
    A["Javalin Context"] --> B["CatalogTradeRoutes.register"] --> C["CatalogEndpoints 四参支付"] --> D["CatalogService 锁单并改变状态"] --> E["MybatisPlusTradeSession 提交"]
    C -->|缺少键| F["400，未进入仓储"]
    E --> G["respond 写回 Reply 状态和正文"]
```

普通商品和订单路径取 `code`，支付、取消、履约取 `orderNo`
。确认支付按幂等键、租户、单号、正文传值。[CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
从类路径加载 [MybatisPlusTradeSession](../ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java)
，它在回调中创建四个 Mapper。新增路由应委派同一 `catalog`，不能把一次请求中的 Mapper 存进 Javalin 单例。

## 用真实商品和订单验证价格快照

[JavalinCatalogRoutes](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/javalin/JavalinCatalogRoutes.java)
从请求头读取 `X-Tenant-Id`，将 JSON 正文交给共享交易入口。下面各次请求使用同一个租户。响应直接读取交易 JSON。

1. `POST /api/goods/TEA` 建立商品和首个 SKU。传入
   `{"spuName":"Tea","skuCode":"TEA-1","skuName":"Small","shopId":7,"salePriceCent":1990}`。
2. `POST /api/orders/TEA-OLD` 提交 `{"shopId":7,"items":[{"skuCode":"TEA-1","quantity":2}]}`。`PUT /api/goods/TEA` 传
   `{"spuName":"Green Tea"}`，再对 `/api/goods/TEA/skus/prices` 发 PUT，传 `{"prices":{"TEA-1":1800}}`。
3. `GET /api/goods?name=Green&page=1&size=1` 从 `records` 读取改名后的商品。按编码批量查询用
   `POST /api/goods/query/batch` 和数组 `["TEA"]`。
4. 换单号 `TEA-NEW` 重复下单，分别读两笔订单。旧单保留 3980 分，新单为 3600 分。
   `GET /api/orders?state=AWAITING_PAYMENT&page=1&size=1` 返回当前租户的待付款订单页。
5. 在 `JavalinEntryContractTest.catalogManagementUsesNewPricesWithoutChangingOrderSnapshots` 继续看 SKU
   新增和删除、下架、逻辑删除与删除后 404。新增示例用例时对照真实 HTTP 和主从明细。

## 监听失败后为何仍要检查现场

启动前 `SpiRegistrationScope` 安装 Guice 事件发布器、国际化提供器以及可选主体。若端口绑定失败，先停止已构造的应用，再关闭注册作用域，清理失败保留在原异常上。正常
`close` 也通过 `stop` 恢复外层线程上下文。应用句柄和调用方传入的 API 各有所有者，注入外部资源时要分别安排释放。

## 在本模块验证

[JavalinEntryContractTest](src/test/java/io/ddd4j/sample/javalin/JavalinEntryContractTest.java) 除重启读取外还用
`failedBasicStartupPreservesCallerContextAndBindFailure` 检查端口冲突，用 `verifiesAggregatePersistenceContract` 确认
MyBatis-Plus 回滚、租户和并发锁。

| 观察结果                         | 代码中的断言                                                                                                                                   |
|----------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后仍能取回匿名入口写入的订单 | [JavalinEntryContractTest](src/test/java/io/ddd4j/sample/javalin/JavalinEntryContractTest.java) · `anonymousEntryPersistsOrdersAcrossRestarts` |

修改独立商品组件时另看 [GoodsControllerTest](src/test/java/io/ddd4j/sample/javalin/goods/web/GoodsControllerTest.java)
。下面的匿名探针应连 `startBasic`。

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-javalin
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.javalin.JavalinSample
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```
