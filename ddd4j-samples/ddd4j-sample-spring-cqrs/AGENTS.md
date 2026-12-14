# ddd4j-sample-spring-cqrs

## Spring 注入的执行器和读快照共享哪个 API

[CatalogCommandExecutor](src/main/java/io/ddd4j/sample/spring/cqrs/CatalogCommandExecutor.java) 从 Spring 环境和发布器构建交易
API，将命令委派给共享执行逻辑。[CatalogTradeController](src/main/java/io/ddd4j/sample/spring/cqrs/CatalogTradeController.java)
以 `executor.api()` 和注入的 `CommandBus`
创建 [CatalogCqrs](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
。因此同一应用内，命令发现依靠 Spring 的装配，重建/读取快照依靠这一份 CQRS 实例。

追一笔支付可依次检查命令是否命中执行器、状态表是否改变、重建请求是否针对相同租户和单号。[CatalogCqrs.project](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
是显式读侧操作。不能通过改变支付接口的查询来源掩盖未重建的投影。

命令经 `SpringCommandBus` 派发。新订单第一次 GET 返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
后读取快照。支付提交后，旧投影仍显示上次状态，显式重建才反映已支付。用同一库重启，再重建一次，比较租户、金额与明细。

## 按改动定位源码

| 源码入口                                                                                        | 维护时关注的行为                                                                                       |
|-------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| [CatalogTradeController](src/main/java/io/ddd4j/sample/spring/cqrs/CatalogTradeController.java) | 分别沿命令提交、显式重建和读取快照进入共享 CQRS 适配。记录完整的租户和订单号。                         |
| [CatalogCommandExecutor](src/main/java/io/ddd4j/sample/spring/cqrs/CatalogCommandExecutor.java) | 从 Spring 发现的执行器追到支持的命令类型与共享 API，区分没有匹配的执行器与命令已经执行但投影尚未重建。 |

## 排查顺序

出现写入成功但读取旧值时，先确认本次请求是否执行过重建，再核对写入和重建使用的数据库。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                               |
|------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 支付提交后从四表重建重新打开的视图 | [SpringCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/spring/cqrs/SpringCatalogCqrsHttpTest.java) · `nativeBusCommitsPaymentAndReopenedViewRebuildsFromFourTables` |

## 从实际入口验收

框架启动参数见 [Spring 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [SpringCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/spring/cqrs/SpringCatalogCqrsHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-spring-cqrs -am verify
```
