# ddd4j-sample-quarkus

## 构建属性决定注册哪组资源

[CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/CatalogTradeResource.java) 带 `@Startup`、`@Singleton`，仅在
`sample.goods.standalone=false` 或缺省时启用。构造器注入 JDBC
配置和领域事件发布器，调用 [CatalogRuntime.start](../ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java)
，将结果交给共享 [CatalogResource](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogResource.java)
在 `/api` 下提供交易。另一路独立商品示例有自己的资源和存储。

因此“路由不存在”先查构建时选择了哪种模式。“交易校验失败”在资源已注册后才沿共享 API 往下追。不要将独立商品模式的数据或权限结果当成共享四表交易的结果。

提交 `POST /api/orders/{orderNo}` 后，从 `GET /api/orders/{orderNo}` 读取已保存的明细。两件单价 1250 分的商品应得到 2500
分总额。用另一租户查询同一订单号应得到 404。改成交价算法进入共享领域与应用模块，HTTP 层保留租户及入参映射。

## 按改动定位源码

| 源码入口                                                                                 | 维护时关注的行为                                                                                               |
|------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------|
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/CatalogTradeResource.java)  | 交易资源继承共享 JAX-RS 端点。构造时取得 JDBC 配置和事件发布器，资源是否加载还取决于 sample.goods.standalone。 |
| [Ddd4jSampleConfig](src/main/java/io/ddd4j/sample/quarkus/config/Ddd4jSampleConfig.java) | 从启动事件观察 Quarkus 注入的核心 SPI。资源是否启用另看 CatalogTradeResource 上的构建条件。                    |

## 排查顺序

只有独立商品接口可用时，先检查构建属性和 CDI 资源是否启用，再定位订单查询及存储。

## 已有行为用例

| 要核对的行为         | 对应用例                                                                                                                            |
|----------------------|-------------------------------------------------------------------------------------------------------------------------------------|
| 运行时注册核心 SPI   | [QuarkusCatalogHttpTest](src/test/java/io/ddd4j/sample/quarkus/QuarkusCatalogHttpTest.java) · `runtimeRegistersCoreSpis`            |
| 资源使用应用级作用域 | [ResourceScopeContractTest](src/test/java/io/ddd4j/sample/quarkus/ResourceScopeContractTest.java) · `resourcesAreApplicationScoped` |

## 从实际入口验收

框架启动参数见 [Quarkus 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```

探针会写入测试商品和订单。模块回归见 [QuarkusCatalogHttpTest](src/test/java/io/ddd4j/sample/quarkus/QuarkusCatalogHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-quarkus -am verify
```
