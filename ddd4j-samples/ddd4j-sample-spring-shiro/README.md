# Spring MVC 与 Shiro 订单样例

## 部署到 Tomcat

按[运行环境表](../README.md#runtime-lines)选择本线的 JDK 和独立 Tomcat。按[数据库配置](../README.md#启动默认订单示例)准备专用 MySQL。让启动 Tomcat 的进程能读到
`CATALOG_JDBC_URL`、`CATALOG_DB_USER` 和 `CATALOG_DB_PASSWORD`。在仓库根目录构建，下面假定本地测试容器的 `CATALINA_BASE` 和
`CATALINA_HOME` 已设好，应用首次部署。

```bash
./mvnw -pl :ddd4j-sample-spring-shiro -am package
cp ddd4j-samples/ddd4j-sample-spring-shiro/target/ddd4j-sample-spring-shiro.war "$CATALINA_BASE/webapps/"
"$CATALINA_HOME/bin/catalina.sh" run
```

[web.xml](src/main/webapp/WEB-INF/web.xml) 通过 `ContextLoaderListener`
加载[根容器](src/main/webapp/WEB-INF/applicationContext.xml)，再由 `DispatcherServlet`
加载[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml)。下文按本地 8080 端口和 `/ddd4j-sample-spring-shiro`
上下文访问。端口由容器配置，改名部署时同步替换请求前缀。

## 调用

[web.xml](src/main/webapp/WEB-INF/web.xml) 通过 `DelegatingFilterProxy`
调用根容器中的过滤器。[RbacConfig.springAccounts](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java)
创建演示用户，[TradeRealm](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/TradeRealm.java)
把角色和有效权限交给
Shiro。[订单拦截器](src/main/java/io/ddd4j/sample/spring/shiro/adapter/web/auth/OrderAccessInterceptor.java)
按操作检查权限。登录后带上同一次会话的凭据，按权访问 [订单接口](src/main/java/io/ddd4j/sample/spring/shiro/adapter/web/controller/CatalogTradeController.java)
。请让测试容器仅监听本机，演示账号只用于本地示例。

```bash
url=http://127.0.0.1:8080/ddd4j-sample-spring-shiro
token=$(curl -fsS -d 'username=writer&password=demo-password' "$url/auth/login" | jq -er '.data.token')
curl -i -H "Cookie: JSESSIONID=$token" "$url/auth/me"
curl -i -H "Cookie: JSESSIONID=$token" -H 'X-Tenant-Id: shop-a' "$url/orders/catalog/orders/T001"
curl -i -X POST -H "Cookie: JSESSIONID=$token" "$url/auth/logout"
curl -i -H "Cookie: JSESSIONID=$token" "$url/auth/me"
```

示例用 `jq` 读取 `data.token`。首次查主体得到 `data.loginId=writer`、`data.operatorId=1002` 和 `data.tenantId=shop-a`
。可在启动前设置 `SAMPLE_TENANT_ID` 并将示例请求头改成同一值。选择其他租户会在业务查询前返回
403。订单需要先用相同租户创建，可沿用[普通样例](../ddd4j-sample-spring/README.md)已写入的记录。没有记录时查订单返回
404。退出后再次读取主体返回 401。换成 `alice` 登录可读，尝试支付应得到 403。

[开发与回归](AGENTS.md) · [选择其他入口](../AGENTS.md#spring-hosts)
