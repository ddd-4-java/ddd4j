# ddd4j-sample-dropwizard

## Environment 如何持有共享 API 与支付缓存

[DropwizardOrderApplication.run](src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderApplication.java) 先根据配置决定是否向
Dropwizard lifecycle 注册幂等缓存管理器，再从配置的 JDBC
参数或默认入口创建 [CatalogRuntime.start](../ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java)
，把 API 注入 [CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/CatalogTradeResource.java) 并向 Jersey
注册。缓存启动时只在缺失时创建，停止时按实例所有权注销。

因此业务已注册、缓存已启动和服务已关闭是三个不同状态。变更资源注册或缓存回收应留在本宿主，支付金额与状态规则仍追到共享交易模块。

提交 `POST /api/orders/{orderNo}` 后，从 `GET /api/orders/{orderNo}` 读取已保存的明细。两件单价 1250 分的商品应得到 2500
分总额。用另一租户查询同一订单号应得到 404。改成交价算法进入共享领域与应用模块，HTTP 层保留租户及入参映射。

## 按改动定位源码

| 源码入口                                                                                                   | 维护时关注的行为                                                             |
|------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------|
| [DropwizardOrderApplication](src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderApplication.java)     | 从应用 run 追到 Jersey 注册的资源，核对配置实际选中的交易数据库。            |
| [DropwizardOrderConfiguration](src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderConfiguration.java) | 启动参数与配置文件在这里映射。只在打包运行时出错时先对照最终生效的连接参数。 |
| [CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/CatalogTradeResource.java)                 | 资源层衔接共享 JAX-RS 交易端点，核对请求租户与返回的状态。                   |

## 排查顺序

区分应用未注册资源、数据库连接失败、按租户未找到订单三种现象，保留启动配置及同一请求的状态和响应体。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                         |
|----------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| 匿名默认入口完成创建、支付及查询 | [NativeDefaultTest](src/test/java/io/ddd4j/sample/dropwizard/NativeDefaultTest.java) · `anonymousDefaultRunsCreateAddPayAndFind` |

## 从实际入口验收

框架启动参数见 [Dropwizard 示例说明](README.md)。数据库变量和测试数据见 [共享 MySQL 配置](../README.md)。用专用测试库启动服务，将
BASE_URL 设置为实际监听地址。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```

探针会写入测试商品和订单。模块回归见 [NativeDefaultTest](src/test/java/io/ddd4j/sample/dropwizard/NativeDefaultTest.java)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-dropwizard -am verify
```
