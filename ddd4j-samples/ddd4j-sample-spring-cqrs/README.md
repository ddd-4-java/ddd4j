# Spring MVC 读写分离订单样例

## 部署到 Tomcat

按[运行环境表](../README.md#runtime-lines)选择本线的 JDK 和独立 Tomcat。按[数据库配置](../README.md#启动默认订单示例)准备专用 MySQL。让启动 Tomcat 的进程能读到
`CATALOG_JDBC_URL`、`CATALOG_DB_USER` 和 `CATALOG_DB_PASSWORD`。在仓库根目录构建，下面假定本地测试容器的 `CATALINA_BASE` 和
`CATALINA_HOME` 已设好，应用首次部署。

```bash
./mvnw -pl :ddd4j-sample-spring-cqrs -am package
cp ddd4j-samples/ddd4j-sample-spring-cqrs/target/ddd4j-sample-spring-cqrs.war "$CATALINA_BASE/webapps/"
"$CATALINA_HOME/bin/catalina.sh" run
```

[web.xml](src/main/webapp/WEB-INF/web.xml) 通过 `ContextLoaderListener`
加载[根容器](src/main/webapp/WEB-INF/applicationContext.xml)，再由 `DispatcherServlet`
加载[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml)。下文按本地 8080 端口和 `/ddd4j-sample-spring-cqrs`
上下文访问。端口由容器配置，改名部署时同步替换请求前缀。

## 调用

[根容器](src/main/webapp/WEB-INF/applicationContext.xml) 用 XML 声明 `SpringCommandBus`，把同一 `CatalogApi`
的执行器提供给框架命令总线。[CatalogTradeController](src/main/java/io/ddd4j/sample/spring/cqrs/adapter/web/controller/CatalogTradeController.java)
使用 `CatalogCqrs`。此入口不要求登录。

用同一个租户按顺序执行以下操作。重复演示时换一个尚未使用的租户，避免商品和订单唯一键冲突。HTTP 创建请求返回 201，响应正文的成功业务码为
200，商品和订单视图位于 `data`。

```bash
base=http://127.0.0.1:8080/ddd4j-sample-spring-cqrs/orders/catalog
tenant=demo-cqrs
curl -i -H "X-Tenant-Id: $tenant" -H 'Content-Type: application/json' \
  -d '{"spuName":"Lunch","skuCode":"S1","skuName":"Weekday","salePriceCent":1250,"shopId":7}' "$base/goods/LUNCH"
curl -i -H "X-Tenant-Id: $tenant" -H 'Content-Type: application/json' \
  -d '{"shopId":7,"items":[{"skuCode":"S1","quantity":2}]}' "$base/orders/T001"
curl -i -H "X-Tenant-Id: $tenant" "$base/orders/T001"
curl -i -X POST -H "X-Tenant-Id: $tenant" "$base/projections/orders/T001"
```

首次 GET 返回 404，`msg` 为“订单尚未投影”。显式推进后，`data.orderState` 为 `AWAITING_PAYMENT`，实付金额仍未确认。接下来支付并比较刷新前后的订单。

```bash
curl -i -H "X-Tenant-Id: $tenant" -H 'Idempotency-Key: checkout-confirmation' \
  -H 'Content-Type: application/json' -d '{"paidAmountCent":2500}' "$base/orders/T001/payment"
curl -i -H "X-Tenant-Id: $tenant" "$base/orders/T001"
curl -i -X POST -H "X-Tenant-Id: $tenant" "$base/projections/orders/T001"
curl -i -H "X-Tenant-Id: $tenant" "$base/orders/T001"
```

支付命令返回 `CONFIRMED`。第一次 GET 仍为 `AWAITING_PAYMENT`，再次投影后，最后一个 GET 显示 `CONFIRMED` 和
`data.paidAmountCent=2500`。原键同额重试不会增加支付事件，换键或改金额应返回 HTTP 409。

## 观察投影指标和重启恢复

在 Tomcat 日志搜索 `ddd4j.sample.orders` 和 `catalog-orders`。日志导出器按周期输出，首次观察时可等待一个导出周期。上面的两次显式推进分别消费下单和支付事件。

| OpenTelemetry 指标              | 观察内容                           |
|---------------------------------|------------------------------------|
| `ddd4j.projection.run.count`    | 处理待投影通知的运行次数，含失败   |
| `ddd4j.projection.event.count`  | 已成功处理的事件数量               |
| `ddd4j.projection.run.duration` | 成功运行耗时，单位为毫秒           |
| `ddd4j.projection.run.error`    | 处理失败次数，失败后检查点保持原值 |

在相同 MySQL 库上重启 WAR。再次 GET 会得到 404，执行上面的投影 POST 从四表重建。无需重新支付。进程内快照和检查点一起重置，直接重建不会制造新事件，日志也不会将它计入事件消费。

[开发与回归](AGENTS.md) · [选择其他入口](../AGENTS.md#spring-hosts)
