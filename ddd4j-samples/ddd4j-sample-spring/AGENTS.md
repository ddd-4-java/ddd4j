# ddd4j-sample-spring

本模块演示无鉴权 Spring MVC。从 [web.xml](src/main/webapp/WEB-INF/web.xml) 读起。[运行步骤与 HTTP 请求](README.md)
使用实际打包产物。

## 从请求定位问题

[CatalogTradeController](src/main/java/io/ddd4j/sample/spring/adapter/web/controller/CatalogTradeController.java) 只声明
`/api`
和依赖。七个交易动作继承自 [SpringCatalogController](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/spring/SpringCatalogController.java)
，直接调用 `CatalogService`。创建时用 `ResponseEntity.status(201).body(R.success(view))`，普通查询返回 `R<GoodsSpuVO>` 或
`R<TradeOrderVO>`。同步 JPA 操作与请求使用同一 Servlet 工作线程。保持支付的四个输入完整，包括幂等键、租户、路径单号、正文。禁止从正文覆盖租户或单号。命令校验和事务由共享应用层处理。

[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml) 在普通模式禁用访问控制，仍安装请求上下文与幂等拦截器。无登录流程时也要清理请求状态。
`X-Tenant-Id` 只演示数据隔离，不证明调用者有权访问租户。不要将本样例直接暴露给公网。

## 先追一笔有失败分支的调价

从 [CatalogManagementController.prices](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/spring/CatalogManagementController.java)
追到 `CatalogService.changePrices`。先用一个商品的两个规格请求调价，再在请求中加入一个不存在的编码。后一请求必须返回
404，数据库和下一次查询仍保留第一次调价的结果。商品写入由 [JpaGoodsSpuRepositoryImpl](../ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/impl/JpaGoodsSpuRepositoryImpl.java)
处理。原订单明细中的名称和价格不能跟着修改。

- 如果库中是新价而详情仍为旧价，先检查写事务成功后是否执行了 `CatalogCache.invalidate`。详情缓存隔离到当前 WAR
  和租户。并行部署多个写入节点时，本地缓存不能使其他节点立即失效。
- 如果 HTTP 为 201，检查响应内 `code=200` 和 `data.skus` 或 `data.items`。检查异常时同时断言 HTTP 状态和 `code`。
  `TradeOperationInterceptor` 在清理主体前发布操作观察结果，调价成功与未命中分别为 200、404。
- 如果付款重试出现冲突，先核对成交明细和原实付金额。支付拒绝空白幂等键，已支付订单的原键同金额重试不产生第二次支付事件。

## 变更边界

业务决策在 `TradeOrder`，事务在 `CatalogService` 与 `JpaTradeSession`。只有 HTTP
签名变化才改本控制器。要登录或投影时使用[同级样例](../AGENTS.md#spring-hosts)
。响应式交易可看 [Vert.x](../ddd4j-sample-vertx/AGENTS.md)。[响应式 HTTP 回归](src/test/java/io/ddd4j/sample/spring/webflux/SpringWebFluxHttpTest.java)
的 Reactor Netty 与 R2DBC 仅存在于测试作用域，不能进入 WAR。

## 容器与回归

在 Servlet 容器中部署本模块的 WAR。`ContextLoaderListener` 先加载[根容器](src/main/webapp/WEB-INF/applicationContext.xml)
，导入 [spring-trade.xml](../ddd4j-sample-bootstrap/src/main/resources/ddd4j-sample/spring-trade.xml)，将 JPA
事务、事件发布器和时钟注入同一个应用服务，在关闭时释放服务与缓存。`DispatcherServlet`
从[MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml)扫描本地 Controller 和共享 MVC 适配器，控制器通过父容器取得交易服务。不要在两个容器重复扫描同一批
Bean。测试容器读同一份部署描述符，生产 WAR 不携带测试服务器。

使用 [本线 JDK](../README.md#runtime-lines) 和 Docker 在仓库根目录执行 `./mvnw -pl :ddd4j-sample-spring -am verify`
。核对 [SpringOrderHttpTest](src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java) 的真实 MySQL 和 HTTP
结果。检查完整矩阵时按[父级验收步骤](../README.md#回归与门禁)核对各宿主的独立报告。
