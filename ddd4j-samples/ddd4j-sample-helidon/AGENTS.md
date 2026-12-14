# ddd4j-sample-helidon

## JAX-RS 单例把共享交易暴露给 Helidon MP

[HelidonOrderApplication](src/main/java/io/ddd4j/sample/helidon/HelidonOrderApplication.java) 构造时取得交易
API，[HelidonOrderApplication.getSingletons](src/main/java/io/ddd4j/sample/helidon/HelidonOrderApplication.java)
将资源实例集合交给 JAX-RS。[CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/CatalogTradeResource.java)
继承共享 [CatalogResource](../ddd4j-sample-order-adapter/src/main/java/io/ddd4j/sample/order/adapter/http/CatalogResource.java)
，路由参数到命令的映射因此能与其他 JAX-RS 宿主一致。启用的资源以单例集合为准。

业务模块改了付款返回而此宿主表现不一致时，从资源取得的实际
API、请求租户和响应转换追踪。身份端点还有 [HelidonTokenResource](src/main/java/io/ddd4j/sample/helidon/HelidonTokenResource.java)
自己的请求入口。涉及交易规则的修复应落在能被其他宿主共用的位置。

提交 `POST /api/orders/{orderNo}` 后，从 `GET /api/orders/{orderNo}` 读取已保存的明细。两件单价 1250 分的商品应得到 2500
分总额。用另一租户查询同一订单号应得到 404。改成交价算法进入共享领域与应用模块，HTTP 层保留租户及入参映射。

## 按改动定位源码

| 源码入口                                                                                      | 维护时关注的行为                                                                   |
|-----------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| [HelidonOrderApplication](src/main/java/io/ddd4j/sample/helidon/HelidonOrderApplication.java) | 从主入口核对交易 API 和 Helidon MP 服务器的装配。                                  |
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/helidon/CatalogTradeResource.java)       | 资源类接入共享 JAX-RS 实现。查端点的注解、参数和响应时，同时定位其继承的实际方法。 |
| [HelidonTokenResource](src/main/java/io/ddd4j/sample/helidon/HelidonTokenResource.java)       | 示例凭据端点在此提供，排查请求进不了交易资源时可先分开核对两类路由。               |

## 排查顺序

发现资源已注册但订单找不到时，核对交易 API 的数据源和租户。JAX-RS 注册成功并不能说明数据库中存在该订单。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                |
|----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------|
| 匿名下单及带过滤条件的查询 | [NativeBasicOrderTest](src/test/java/io/ddd4j/sample/helidon/NativeBasicOrderTest.java) · `defaultsAllowAnonymousOrderAndFilteredQuery` |

## 从实际入口验收

框架启动参数见 [Helidon MP 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```

探针会写入测试商品和订单。模块回归见 [NativeBasicOrderTest](src/test/java/io/ddd4j/sample/helidon/NativeBasicOrderTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-helidon -am verify
```
