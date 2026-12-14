# ddd4j-sample-dropwizard-cqrs

## Jersey 注册的资源就是这份读模型的入口

[DropwizardCqrsApplication.run](src/main/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCqrsApplication.java) 根据应用配置创建共享
API 并向 Jersey 注册 [CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/cqrs/CatalogTradeResource.java)
。资源构造函数把 `CatalogCqrs.executor(api)`
接到 [DropwizardCommandBus](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/command/DropwizardCommandBus.java)
，再用该总线与 API
创建 [CatalogCqrs](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
。它以资源实例持有命令和读模型的协作关系。

新订单可在写侧提交后暂时读不到快照，显式 `project` 会从同一业务数据重建它。调整应用对象或资源构造时，不要让每次 GET 都重建
CQRS 实例，否则即使 JDBC 连接正确，前一次请求建立的快照也无法被后续请求使用。

命令经 `DropwizardCommandBus` 派发。新订单第一次 GET 返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
后读取快照。支付提交后，旧投影仍显示上次状态，显式重建才反映已支付。用同一库重启，再重建一次，比较租户、金额与明细。

## 按改动定位源码

| 源码入口                                                                                                      | 维护时关注的行为                                                                             |
|---------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------|
| [DropwizardCqrsApplication](src/main/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCqrsApplication.java)     | 从配置选择交易 API，再检查注册到 Jersey 的 CQRS 资源实例。                                   |
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/cqrs/CatalogTradeResource.java)               | 资源构造时选择 Dropwizard 命令总线并接入共享执行器。定位问题时核对应用启动实际走的构造入口。 |
| [DropwizardCqrsConfiguration](src/main/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCqrsConfiguration.java) | 读取数据库设置时保留实际启用的配置，重启重建必须能找到前一次提交的订单。                     |

## 排查顺序

路径已注册但写入后持续 404 时，区分资源未匹配、尚无投影和重启连接了另一数据库。

## 已有行为用例

| 要核对的行为                  | 对应用例                                                                                                                                                              |
|-------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 重启后从 MySQL 重建已支付订单 | [DropwizardCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCatalogCqrsHttpTest.java) · `nativeServerRebuildsPaidOrderFromMySqlOnRestart` |

## 从实际入口验收

框架启动参数见 [Dropwizard 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [DropwizardCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/dropwizard/cqrs/DropwizardCatalogCqrsHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-dropwizard-cqrs -am verify
```
