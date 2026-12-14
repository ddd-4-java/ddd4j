# ddd4j-sample-helidon-cqrs

## 这个 Helidon 样例显式选择核心命令总线

[HelidonCqrsJaxRsApplication.getSingletons](src/main/java/io/ddd4j/sample/helidon/cqrs/HelidonCqrsJaxRsApplication.java)
暴露 [CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/cqrs/CatalogTradeResource.java)。资源从共享交易 API 创建
`CatalogCqrs.executor(api)`
，用核心 [DefaultCommandBus](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java)
包装这一份执行器，再把总线与 API
传给 [CatalogCqrs](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
。理解这里的命令发现要看资源构造器中明确传入的列表。

同一实例提供写命令、快照读取和显式重建。修改 Helidon 的 CDI 扩展不会自动改变这个构造函数选用的总线。若新增交易命令，应让共享执行器能路由它，然后沿资源交接检查写、建、读三步。

命令经 `DefaultCommandBus` 派发。新订单第一次 GET 返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
后读取快照。支付提交后，旧投影仍显示上次状态，显式重建才反映已支付。用同一库重启，再重建一次，比较租户、金额与明细。

## 按改动定位源码

| 源码入口                                                                                                   | 维护时关注的行为                                                                      |
|------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| [HelidonCqrsJaxRsApplication](src/main/java/io/ddd4j/sample/helidon/cqrs/HelidonCqrsJaxRsApplication.java) | 通过 JAX-RS Application 提供资源实例。查路由未发布时从实际返回的资源集合开始。        |
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/cqrs/CatalogTradeResource.java)               | 用 DefaultCommandBus 和共享执行器构造 CatalogCqrs，命令分派直接沿这里的构造关系追踪。 |
| [HelidonCqrsApplication](src/main/java/io/ddd4j/sample/helidon/cqrs/HelidonCqrsApplication.java)           | 服务器启动和资源装配在此衔接，核对传入的交易 API 再看查询快照。                       |

## 排查顺序

有路由但无快照时，从写命令、重建端点和快照读取的顺序定位，避免把所有 404 都归因于资源未注册。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                     |
|----------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后重建已支付订单的快照 | [HelidonCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/helidon/cqrs/HelidonCatalogCqrsHttpTest.java) · `nativeServerRebuildsPaymentSnapshotAfterRestart` |

## 从实际入口验收

框架启动参数见 [Helidon MP 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [HelidonCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/helidon/cqrs/HelidonCatalogCqrsHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-helidon-cqrs -am verify
```
