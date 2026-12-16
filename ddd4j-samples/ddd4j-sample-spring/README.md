# 无鉴权 Spring MVC 订单样例

## 部署到 Tomcat

按[运行环境表](../README.md#runtime-lines)选择本线的 JDK 和独立 Tomcat。按[数据库配置](../README.md#启动默认订单示例)准备专用 MySQL。让启动 Tomcat 的进程能读到
`CATALOG_JDBC_URL`、`CATALOG_DB_USER` 和 `CATALOG_DB_PASSWORD`。在仓库根目录构建，下面假定本地测试容器的 `CATALINA_BASE` 和
`CATALINA_HOME` 已设好，应用首次部署。

```bash
./mvnw -pl :ddd4j-sample-spring -am package
cp ddd4j-samples/ddd4j-sample-spring/target/ddd4j-sample-spring.war "$CATALINA_BASE/webapps/"
"$CATALINA_HOME/bin/catalina.sh" run
```

[web.xml](src/main/webapp/WEB-INF/web.xml) 通过 `ContextLoaderListener`
加载[根容器](src/main/webapp/WEB-INF/applicationContext.xml)，再由 `DispatcherServlet`
加载[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml)。下文按本地 8080 端口和 `/ddd4j-sample-spring`
上下文访问。端口由容器配置，改名部署时同步替换请求前缀。

## 调用

[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml) 扫描当前应用的 Web 适配包与共享的 MVC
控制器，注册 [CatalogTradeController](src/main/java/io/ddd4j/sample/spring/adapter/web/controller/CatalogTradeController.java)。
`GET /auth/me` 返回 404。业务请求无需登录，仍需 `X-Tenant-Id`。服务端按租户查询，其他租户的订单不可见。

在新库中依次创建商品、下单、确认支付，再从原库读取订单。

```bash
url=http://127.0.0.1:8080/ddd4j-sample-spring/api
headers=(-H 'X-Tenant-Id: shop-a' -H 'Content-Type: application/json')
curl -i "${headers[@]}" -d '{"spuName":"Lunch","skuCode":"S1","skuName":"Weekday","salePriceCent":1250,"shopId":7}' "$url/goods/LUNCH"
curl -i "${headers[@]}" -d '{"shopId":7,"items":[{"skuCode":"S1","quantity":2}]}' "$url/orders/T001"
curl -i "${headers[@]}" -H 'Idempotency-Key: pay-T001' -d '{"paidAmountCent":2500}' "$url/orders/T001/payment"
curl -i "${headers[@]}" "$url/orders/T001"
```

在 Bash 中预期依次得到 201、201、200、200。使用同一键与金额重试支付得到 200，改金额得到 409，漏键得到 400。换租户查同一订单得到
404。

## 用同一规格验证新旧订单

接上面的 Bash 会话。创建商品和创建订单时 HTTP 为 201，响应中的 `code` 为 200。后续访问从 `data` 读取字段。下面的两个订单相差
700 分，原因是成交单价发生了变化。

```bash
curl -fsS "${headers[@]}" "$url/goods/LUNCH"
curl -fsS "${headers[@]}" -X PUT -d '{"spuName":"Lunch set"}' "$url/goods/LUNCH"
curl -fsS "${headers[@]}" -d '{"skus":[{"skuCode":"S2","skuName":"Weekend","salePriceCent":900}]}' "$url/goods/LUNCH/skus"
curl -fsS "${headers[@]}" -X PUT -d '{"prices":{"S1":1600,"S2":800}}' "$url/goods/LUNCH/skus/prices"
curl -fsS "${headers[@]}" -d '{"shopId":7,"items":[{"skuCode":"S1","quantity":2}]}' "$url/orders/T002"
curl -fsS "${headers[@]}" "$url/orders/T001"
curl -fsS "${headers[@]}" "$url/orders/T002"
curl -fsS "${headers[@]}" "$url/goods?name=Lunch&page=1&size=10"
curl -fsS "${headers[@]}" "$url/orders?state=AWAITING_PAYMENT&page=1&size=10"
```

`T001` 的 `data.grossAmountCent` 为 2500，`data.items[0].unitPriceCent` 为 1250，成交名称为 `Lunch`。`T002` 的这两个金额应为
3200 和 1600。分页在 `data.total` 和 `data.records` 中返回父记录总数及当前页的完整聚合。

以下操作仅在专用样例库执行。删除商品后查商品得到 404，查询已经成交的订单仍能还原明细。

```bash
curl -fsS "${headers[@]}" -d '["LUNCH"]' "$url/goods/query/batch"
curl -fsS "${headers[@]}" -X DELETE "$url/goods/LUNCH/skus/S2"
curl -fsS "${headers[@]}" -X PUT -d '{"onSale":false}' "$url/goods/LUNCH/sale"
curl -fsS "${headers[@]}" -X DELETE "$url/goods/LUNCH"
curl -i "${headers[@]}" "$url/goods/LUNCH"
curl -fsS "${headers[@]}" "$url/orders/T001"
```

[开发与回归](AGENTS.md) · [选择其他入口](../AGENTS.md#spring-hosts)
