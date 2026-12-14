# ddd4j-sample-vertx

## 把异步 HTTP 和同步交易隔在路由边界

[VertxOrderApplication.start](src/main/java/io/ddd4j/sample/vertx/VertxOrderApplication.java) 建立 Vert.x
服务，给 [VertxOrderRoutes](src/main/java/io/ddd4j/sample/vertx/VertxOrderRoutes.java)
提供已经装配好的 [CatalogEndpoints](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogEndpoints.java)
。路由从 RoutingContext 提取 HTTP 输入，将交易返回的状态和正文写回响应。宿主拥有事件循环和 HTTP
生命周期，数据库事务仍由共享 [CatalogDatabase](../ddd4j-sample-order-jdbc/src/main/java/io/ddd4j/sample/order/infrastructure/CatalogDatabase.java)
管理。

修改同步存储调用时，查它实际在哪个工作段执行以及谁负责结束响应。修改订单状态的转换则追到共享应用服务。服务启动或关闭的问题先查本应用持有的
Vert.x 实例，避免在共享交易服务里创建第二个服务器。

提交 `POST /api/orders/{orderNo}` 后，从 `GET /api/orders/{orderNo}` 读取已保存的明细。两件单价 1250 分的商品应得到 2500
分总额。用另一租户查询同一订单号应得到 404。改成交价算法进入共享领域与应用模块，HTTP 层保留租户及入参映射。

## 按改动定位源码

| 源码入口                                                                                | 维护时关注的行为                                                                  |
|-----------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------|
| [VertxOrderApplication](src/main/java/io/ddd4j/sample/vertx/VertxOrderApplication.java) | 从启动代码定位 Vert.x、HTTP 服务与交易端点实例的建立和关闭。                      |
| [VertxOrderRoutes](src/main/java/io/ddd4j/sample/vertx/VertxOrderRoutes.java)           | 沿 Router 中注册的方法和路径追到共享交易 API。核对路由参数和 Reply 写回时的状态。 |

## 排查顺序

落库正确但调用方收到错误时，先核对路由里的参数转换和响应写回。数据库错误则回到共享交易启动与仓储。

## 已有行为用例

| 要核对的行为         | 对应用例                                                                                                                       |
|----------------------|--------------------------------------------------------------------------------------------------------------------------------|
| 默认应用允许匿名订单 | [VertxBasicMainTest](src/test/java/io/ddd4j/sample/vertx/VertxBasicMainTest.java) · `defaultApplicationAcceptsAnonymousOrders` |

## 从实际入口验收

框架启动参数见 [Vert.x 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```

探针会写入测试商品和订单。模块回归见 [VertxBasicMainTest](src/test/java/io/ddd4j/sample/vertx/VertxBasicMainTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-vertx -am verify
```
