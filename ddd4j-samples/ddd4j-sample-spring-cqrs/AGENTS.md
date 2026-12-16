# ddd4j-sample-spring-cqrs

这个独立 WAR
用同一笔交易解释两个时间点。支付事务提交后，命令结果已经是已支付。调用投影接口前，读模型仍可能是待支付。可直接按 [README](README.md)
在同一租户观察两者。

## 从 Spring XML 找到真实的装配

1. [web.xml](src/main/webapp/WEB-INF/web.xml) 用 `ContextLoaderListener`
   建立[根容器](src/main/webapp/WEB-INF/applicationContext.xml)
   ，导入[共享 JPA 事务与缓存](../ddd4j-sample-bootstrap/src/main/resources/ddd4j-sample/spring-trade.xml)。
   `CatalogService` 只创建一次，持有交易事务工厂和 `SpringDomainEventPublisher`。根容器停止时关闭服务、应用自己的缓存和
   OTel 指标提供器。
2. `CatalogRuntime.fromService` 沿用上述服务。根容器通过 `catalogApi.executor()`
   导出 [CatalogCommands](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java)，
   `SpringCommandBus` 在单例初始化后发现执行器。商品建档和下单传递已解析的命令，保留宿主命令总线。
3. `DispatcherServlet` 的 [MVC 子容器](src/main/webapp/WEB-INF/spring-mvc.xml) 只扫描 Web
   适配包。[控制器](src/main/java/io/ddd4j/sample/spring/cqrs/adapter/web/controller/CatalogTradeController.java) 从父容器获得
   `CatalogCqrs` 和投影运行器。HTTP 返回 `ResponseEntity<R<GoodsSpuVO>>` 或 `ResponseEntity<R<TradeOrderVO>>`
   ，状态码、错误信息与数据由 [TradeResponses](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/spring/TradeResponses.java)
   统一映射。不要在控制器创建总线、交易连接或视图。
4. `projectedQueries`
   只注册根容器的 [CatalogOrderView](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/CatalogOrderView.java)。
   `GET /orders/catalog/orders/{code}` 只问快照，不得在查不到时悄悄回源。下文的投影过程更新同一个视图。

## 从提交事件追到检查点

```mermaid
sequenceDiagram
    participant C as 命令总线
    participant S as CatalogService
    participant E as SpringOrderProjection
    participant V as CatalogOrderView
    participant Q as 查询总线
    C->>S: 确认实付金额
    S->>S: 锁定订单并提交四表交易
    S->>E: 发布已提交的支付事件
    Q->>V: 仍读取上次已发布的快照
    E->>E: 显式 POST 触发 ProjectionRunner
    E->>V: 以租户和订单号重读已提交数据
    alt 快照发布成功
        E->>E: 保留新检查点并记录处理数和耗时
        Q->>V: 读到当前状态
    else 交易读取或快照转换失败
        E->>E: 恢复旧位置并保留待处理通知
        Q->>V: 仍读到上次成功的状态
    end
```

[SpringOrderProjection](src/main/java/io/ddd4j/sample/spring/cqrs/projection/SpringOrderProjection.java) 订阅下单、支付、取消和履约的
Spring 事件。交易事实由 [CatalogService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)
在成功提交后发布。错误金额和原键同金额重复支付不能额外推进事件位置。

- 按 `TradeOrderQuery(tenantId, orderNo)` 隔离通知计数和检查点。每个订单只记录已收到的通知数量，不保存一串事件正文。运行前读取本轮上限，期间收到的通知留在下一轮。
- [ProjectionRunner](../../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/readmodel/ProjectionRunner.java) 用
  `DefaultProjectionService` 查询位置。读取器按块生成刷新请求，同一订单在一个块内只执行一次交易查询，指标按实际通知数增加。
- `OrderStream` 实现 `ProjectionCommitter`
  。同一订单的推进和位置读取共用一把锁。先校验旧位置，锁内暂存新位置，随后使用视图的原子替换发布快照。读取或转换失败时旧快照保留，位置在解锁前还原，重试可重新处理该批。
- 检查点与读模型同在进程内。显式投影时如果没有待处理通知，就直接从已提交的四表重建，既支持重启，也能修复漏掉的通知。重建不伪造事件数。该设计未提供跨进程投影协调或持久事件日志，不能把该位置解释成数据库的全局提交顺序。

## 指标、故障和验证

[OpenTelemetryProjectionMetrics](../../ddd4j-metrics/src/main/java/io/ddd4j/metrics/OpenTelemetryProjectionMetrics.java)
接收真实运行回调。XML 注册的 OTel SDK 定期向日志导出指标，作用域为 `ddd4j.sample.orders`，流名固定为 `catalog-orders`
。避免将订单号或租户作为指标标签。回源重建和事件消费的计量口径见 [运行步骤](README.md)。

使用 [本线 JDK](../README.md#runtime-lines) 和 Docker，在根目录运行 `./mvnw -pl :ddd4j-sample-spring-cqrs -am verify`。确认两个测试报告均有实际执行记录。

- [SpringCatalogCqrsHttpTest](src/test/java/io/ddd4j/sample/spring/cqrs/SpringCatalogCqrsHttpTest.java) 用 MySQL 和真实
  HTTP 验证根容器、命令总线、响应契约、检查点隔离、错误金额、重复支付和重启恢复。
- [SpringOrderProjectionTest](src/test/java/io/ddd4j/sample/spring/cqrs/SpringOrderProjectionTest.java)
  在第二次读取故意失败，确认旧快照和位置保持不变，再次推进成功。用 OTel SDK 的内存读取器核对三次运行、两次已处理事件、两次成功耗时和一次错误。
