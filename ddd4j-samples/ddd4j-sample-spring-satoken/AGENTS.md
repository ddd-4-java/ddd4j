# ddd4j-sample-spring-satoken

本模块演示 Spring MVC 与 Sa-Token。从 [web.xml](src/main/webapp/WEB-INF/web.xml) 读起。[运行步骤与 HTTP 请求](README.md)
使用实际打包产物。

## 认证与授权

[XML 根容器](src/main/webapp/WEB-INF/applicationContext.xml)
用 [RbacConfig.springAccounts](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java)
初始化账户。登录控制器和 [OrderPermissions](src/main/java/io/ddd4j/sample/spring/satoken/adapter/web/auth/OrderPermissions.java)
使用同一份服务。`alice` 通过读者角色只读，`writer` 直接持有读写权限，不能额外赋予写入角色。控制器只把认证失败映射为 401。

[登录控制器](src/main/java/io/ddd4j/sample/spring/satoken/adapter/web/controller/AuthenticationController.java)
先调用 [RbacService.authenticate](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/rbac/RbacService.java) 校验账户，再由
Sa-Token 建立或注销会话。`/auth/me` 通过 DDD4J 的 `SubjectProvider`
读取本次请求主体。[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml)
注册的 [OrderAccessInterceptor](src/main/java/io/ddd4j/sample/spring/satoken/adapter/web/auth/OrderAccessInterceptor.java)
保护 `/orders/**` 和 `/api/**`，`/auth/me` 和 `/auth/logout` 仅要求有效会话。

## 从登录到交易写入

[共享 MVC 拦截器](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/spring/TradeAccessInterceptor.java)
使用 `SubjectProvider`
读取当前会话。交易入口声明 [TradePermission](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/rbac/TradePermission.java)
，缺少声明时拒绝，动作由 原生 Sa-Token 校验。商品创建、修改、查询、删除、上下架及 SKU 调价各有权限，订单创建、查询、支付、履约和取消也分别检查。

- [RbacConfig.springMembers](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java)
  将当前应用演示用户归入 `SAMPLE_TENANT_ID` 指定的租户，默认 `shop-a`。`alice` 对应 1001，`writer` 对应
  1002。实际系统应从成员表读取这些数据。
- `X-Tenant-Id` 只能选择已有成员关系中的租户。缺失、重复或越权均返回 403。`X-User-Id` 不参与授权或审计。授权通过后，当前线程绑定可信主体和
  `sample.operatorId`，外层 DDD4J MVC 拦截器恢复原请求上下文。
- `PUT /api/goods/{code}/skus/prices` 需要 `goods:sku:price`。`writer` 调价成功后检查四张表的创建者和 SKU
  最近更新者，并复读原订单成交快照。`alice` 调价、支付和 `writer` 取消订单均应得到 403。
- 登录令牌使用 `R<LoginVO>` 返回，当前人包括登录名、操作人 ID 和租户，退出返回 `R<Void>`。错误也保留统一响应和真实 HTTP 状态。

[SaTokenContextFilter](src/main/java/io/ddd4j/sample/spring/satoken/adapter/web/auth/SaTokenContextFilter.java) 为当前线程绑定
Sa-Token 的 Jakarta 请求与响应，离开时清理。应用启动时保存原有 SaManager 上下文和权限实现，关闭时仅恢复本应用仍持有的注册。保持
Sa-Token 依赖随本 WAR 加载，避免把静态状态共享到其他应用。

## 失败路径

未登录时拒绝请求，权限不符返回
403。认证通过后才由[交易控制器](src/main/java/io/ddd4j/sample/spring/satoken/adapter/web/controller/CatalogTradeController.java)
委派 `CatalogService`，领域拒绝与不存在仍用共享 HTTP 映射。越权租户在业务查询前被拒绝，已授权租户查不到业务记录时返回 404。

变更时在根路径和 `/sample` 下复用同一真实工作线程，分别检查允许、拒绝、业务异常、退出后状态。过滤器退出后不得留下前一个请求的身份。

## 容器与回归

在 Servlet 容器中部署本模块的 WAR。`ContextLoaderListener` 先加载[根容器](src/main/webapp/WEB-INF/applicationContext.xml)
，注入共享 XML 的交易工厂、事件发布器与时钟创建 `CatalogService`并在关闭时调用 `CatalogService.close`。`DispatcherServlet`
从[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml)扫描本应用适配包与共享 Spring 适配包，控制器通过父容器取得交易服务。不要在两个容器重复扫描同一批
Bean。测试容器读同一份部署描述符，生产 WAR 不携带测试服务器。

使用 [本线 JDK](../README.md#runtime-lines) 和 Docker 在仓库根目录执行 `./mvnw -pl :ddd4j-sample-spring-satoken -am verify`
。核对 [SpringSatokenHttpTest](src/test/java/io/ddd4j/sample/spring/satoken/SpringSatokenHttpTest.java) 的真实 MySQL 和
HTTP 结果。检查完整矩阵时按[父级验收步骤](../README.md#回归与门禁)核对各宿主的独立报告。
