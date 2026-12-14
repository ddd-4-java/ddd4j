# ddd4j-sample-quarkus-cqrs

## Arc 装配在哪里把命令和查询接到同一份交易数据

[CatalogCommandExecutor](src/main/java/io/ddd4j/sample/quarkus/cqrs/CatalogCommandExecutor.java) 用注入的连接参数和发布器建立交易
API，并向总线暴露它能执行的命令。[CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/cqrs/CatalogTradeResource.java)
取同一 `executor.api()`
及注入的命令总线创建 [CatalogCqrs](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
，继承共享 JAX-RS CQRS 路由。新增命令首先要能被容器中的执行器识别。

写命令产生订单状态。快照查询和手动重建通过资源持有的 CQRS 实例工作。运行时的 CDI
启动与这条样例的视图重建入口各有触发条件。定位写成读空时，应核实租户、重建端点和快照，不能直接据此判断启动失败。

命令经容器注入的 `CommandBus` 派发。新订单第一次 GET 返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
后读取快照。支付提交后，旧投影仍显示上次状态，显式重建才反映已支付。用同一库重启，再重建一次，比较租户、金额与明细。

## 按改动定位源码

| 源码入口                                                                                         | 维护时关注的行为                                                               |
|--------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/quarkus/cqrs/CatalogTradeResource.java)     | 从 JAX-RS 根路径和继承的共享 CQRS 资源进入，核对资源取得的命令总线与交易 API。 |
| [CatalogCommandExecutor](src/main/java/io/ddd4j/sample/quarkus/cqrs/CatalogCommandExecutor.java) | CDI 执行器接收支持的命令并交给共享实现。排查未分派先记录命令的实际类型。       |
| [QuarkusCqrsApplication](src/main/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCqrsApplication.java) | 启动问题先从 Quarkus 示例入口和容器装配定位。路由已可达再查写入与投影位置。    |

## 排查顺序

新订单可写但不可读时，单独保留显式重建操作的响应和重建后的第一次读取。

## 已有行为用例

| 要核对的行为                             | 对应用例                                                                                                                                                                        |
|------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 原生分派、CDI 事件与四表事务及快照的衔接 | [QuarkusCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCatalogCqrsHttpTest.java) · `nativeCommandBusAndCdiEventJoinFourTableTransactionAndSnapshotView` |

## 从实际入口验收

框架启动参数见 [Quarkus 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode cqrs --check-legacy-routes
```

探针会写入测试商品和订单。模块回归见 [QuarkusCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/quarkus/cqrs/QuarkusCatalogCqrsHttpTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-quarkus-cqrs -am verify
```
