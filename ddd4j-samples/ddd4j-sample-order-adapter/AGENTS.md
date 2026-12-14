# ddd4j-sample-order-adapter

## 如何给不同宿主一份相同的交易应答

付款从请求适配进入应用服务。[CatalogEndpoints.confirmPayment](src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java)
的带幂等键重载校验输入，[CatalogApi.confirmPayment](src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java) 读取
JSON
中整型分值、构造支付命令，经总线进入 [CatalogService.confirmPayment](../ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java)
，结果再转为 [Reply](src/main/java/io/ddd4j/sample/order/adapter/http/Reply.java) 的状态和响应体。Servlet、Javalin、Vert.x
可以各自写回响应，但无须各自解释支付金额。

[CatalogCqrs.order](src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)
对有效键读取投影，[CatalogCqrs.project](src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java) 显式重建它。共享
JAX-RS Resource 复用的是这些 HTTP 语义。业务状态错误沿命令链追踪。写入成功而读侧未变化，应先看同一租户的快照是否已重建。

```mermaid
flowchart LR
  H["框架 HTTP 端点"] --> A["CatalogApi：解析输入，执行命令"]
  A --> S["应用服务写入交易状态"]
  H --> Q["CatalogCqrs.project"]
  Q --> V["从交易状态重建快照"]
  H --> R["CatalogCqrs.order"]
  R --> V2["查询租户的订单快照"]
  V --> V2
```

HTTP 请求在这里转换成共享命令或查询。普通读取可直接返回订单，CQRS 读取由显式投影驱动。改路径、请求字段或状态映射时，同时检查框架路由及
HTTP 探针。数据库事务与 Mapper 归 JDBC 模块。

## 按改动定位源码

| 源码入口                                                                                   | 维护时关注的行为                                                                                                    |
|--------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| [CatalogEndpoints](src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java) | 从共享操作签名核对传入的租户、商品或订单标识与请求体。支付重载还处理幂等键。HTTP 路径由各原生适配或共享资源类绑定。 |
| [CatalogApi](src/main/java/io/ddd4j/sample/order/adapter/http/CatalogApi.java)             | 同步交易端点在这里衔接应用服务。排查请求成功但数据不符时检查租户、标识与返回视图映射。                              |
| [CatalogCqrs](src/main/java/io/ddd4j/sample/order/adapter/http/CatalogCqrs.java)           | 命令写入、重建投影和读快照是三个入口。核对顺序后再判断 404 或旧状态是否属于异常。                                   |

## 排查顺序

调整公开 HTTP 契约前检查各框架复用的适配类型，尤其留意继承共享资源与手动注册路由这两种接入方式。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                              |
|----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 拒绝其他租户的聚合子项     | [CatalogArchitectureTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java) · `aggregatesRejectChildrenFromAnotherTenant` |
| 交易事务结束时恢复外层租户 | [CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java) · `catalogTransactionScopesAndRestoresTenant`               |

## 回归

优先运行 [CatalogArchitectureTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogArchitectureTest.java)、[CatalogTradeTest](../ddd4j-sample-order-start/src/test/java/io/ddd4j/sample/order/CatalogTradeTest.java)
。这些用例位于 ddd4j-sample-order-start，从仓库根目录选择该模块。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am -Dtest=CatalogArchitectureTest,CatalogTradeTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-samples/ddd4j-sample-order-start -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
