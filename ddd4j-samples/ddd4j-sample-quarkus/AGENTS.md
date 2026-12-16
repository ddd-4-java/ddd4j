# ddd4j-sample-quarkus

**先从构建属性判断当前产物包含哪组资源，再排查数据库。**
默认交易使用 [Panache 聚合仓储](../ddd4j-sample-infrastructure-panache/AGENTS.md)。独立商品模式有自己的资源、查询和内存仓储，测试时仍要满足持久化单元启动条件。

## 哪个入口会出现在 /api

```mermaid
flowchart TD
    A["Arc 构建时读取 sample.goods.standalone"] --> B["缺省或 false"] --> C["CatalogTradeResource 单例启动"] --> D["CatalogRuntime 与 PanacheTradeSession"]
    A -->|true| E["GoodsResource 与 GoodsQueryResource"] --> F["独立商品仓储"]
```

[CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/adapter/web/resource/CatalogTradeResource.java) 由
`@Startup` 和 `@Singleton` 在启动阶段创建。`@IfBuildProperty`
允许属性缺失。资源只接收交易入口。[CatalogConfiguration](src/main/java/io/ddd4j/sample/quarkus/start/config/CatalogConfiguration.java)
读取 `catalog.jdbc.url`、`catalog.db.user` 和 `catalog.db.password`，把 CDI
发布器传给 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
。端点方法继承 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)。[Ddd4jSampleConfig](src/main/java/io/ddd4j/sample/quarkus/config/Ddd4jSampleConfig.java)
的启动观察器可以帮助诊断核心 SPI，它不负责选择路由。

切换到 `sample.goods.standalone=true` 要在构建或测试 profile
中选择。[GoodsStandaloneProfile](src/test/java/io/ddd4j/sample/quarkus/GoodsStandaloneProfile.java)、[GoodsResource](src/main/java/io/ddd4j/sample/quarkus/adapter/web/resource/GoodsResource.java)、[GoodsQueryResource](src/main/java/io/ddd4j/sample/quarkus/adapter/web/resource/GoodsQueryResource.java)
和 [InMemoryGoodsSpuRepository](../ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/goods/InMemoryGoodsSpuRepository.java)
用于独立商品功能。不要把独立商品的查询结果当作在交易表创建了可售规格。

## 下单后从哪里读回

1. 查看 [application.properties](src/main/resources/application.properties)。HTTP 默认端口 8080，测试端口随机。Agroal 的
   `quarkus.datasource.jdbc.url` 与四表初始化共用 `catalog.jdbc.url`。单独覆盖前者可能让建表和写入走到两个库。
2. 在 `POST /api/goods/{code}`
   创建商品，再用同租户、同门店下单。[PanacheTradeSession](../ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/PanacheTradeSession.java)
   从 Arc 取得行仓储，并在独立 JTA 事务中绑定聚合仓储。若找不到实体，先看增强索引及两个受管实体包。
3. 付款读取 `Idempotency-Key` 和 `X-Tenant-Id`。交易提交后由 CDI 观察支付事件。用原键和相同金额再试一次，订单不重复变更。其他租户按同一单号读取应得到
   404。

## 区分启动配置和测试配置

配置默认
`ddd4j.quarkus.web.bearer-required=false`。[QuarkusCatalogHttpTest](src/test/java/io/ddd4j/sample/quarkus/QuarkusCatalogHttpTest.java)
用 `BearerProfile` 特意要求凭据，`nativeBearerAndCdiEventProtectTheFourTableTransaction`
会先观察匿名拒绝。[CatalogDatabaseResource](src/test/java/io/ddd4j/sample/quarkus/CatalogDatabaseResource.java) 提供隔离
MySQL。`verifiesAggregatePersistenceContract` 在真实容器内验证 Panache。

## 在本模块验证

[ResourceScopeContractTest](src/test/java/io/ddd4j/sample/quarkus/ResourceScopeContractTest.java) 约束独立资源的 CDI
范围，交易资源本身为启动单例。[BasicOrderHttpTest](src/test/java/io/ddd4j/sample/quarkus/BasicOrderHttpTest.java)
关注普通订单请求，[GoodsResourceTest](src/test/java/io/ddd4j/sample/quarkus/goods/GoodsResourceTest.java) 关注独立商品。

| 观察结果             | 代码中的断言                                                                                                                        |
|----------------------|-------------------------------------------------------------------------------------------------------------------------------------|
| 运行时注册核心 SPI   | [QuarkusCatalogHttpTest](src/test/java/io/ddd4j/sample/quarkus/QuarkusCatalogHttpTest.java) · `runtimeRegistersCoreSpis`            |
| 资源使用应用级作用域 | [ResourceScopeContractTest](src/test/java/io/ddd4j/sample/quarkus/ResourceScopeContractTest.java) · `resourcesAreApplicationScoped` |

下面的探针连接默认交易配置。若出现整组路由 404，先查构建属性。单个订单 404 才继续核对租户、订单号和数据源。

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。运行打包生成的应用，保留整个
`quarkus-app` 目录。

```sh
module=ddd4j-samples/ddd4j-sample-quarkus
./mvnw -pl "$module" -am verify
java -jar "$module/target/quarkus-app/quarkus-run.jar"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```
