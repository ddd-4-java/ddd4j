# ddd4j-sample-testkit

**先确定需要验证哪一层，再选入口。** 宿主测试负责创建服务器、身份后端和数据库。这里提供能够在不同宿主重复使用的输入、传输方式与行为断言。只调用测试驱动不能证明真实路由已经注册。

## 给新认证宿主编写驱动

实现 [AuthSampleDriver](src/main/java/io/ddd4j/sample/testkit/AuthSampleDriver.java)，让每个方法都经过宿主真实的请求绑定和退出清理。
`contextPrincipal()` 在外侧观察当前主体，不要在该方法里先清空上下文。

```java
SampleContractAssertions.authentication(
        engine, driver, username, password, expectedPrincipal,
        allowedPermission, deniedPermission, expectedResource);
```

[SampleContractAssertions](src/main/java/io/ddd4j/sample/testkit/SampleContractAssertions.java) 只接受 `satoken` 或
`shiro`。名称无效时在调用驱动之前失败。以下各步都要能单独定位清理缺失。

| 步骤                 | 驱动方法                             | 成功信号                                         |
|----------------------|--------------------------------------|--------------------------------------------------|
| 登录并复用凭据       | `login`、`authenticatedPrincipal`    | 以返回的 token 读到预期身份                      |
| 已授予与未授予的权限 | 两次 `authorizedResource`            | 允许时得到预期资源，拒绝时抛 `SecurityException` |
| 强制业务故障         | `failingRequest`                     | `IllegalStateException` 透出，外部主体仍为空     |
| 注销后重放           | `logout` 再 `authenticatedPrincipal` | 旧凭据被拒绝，不能复用线程上一次遗留的登录态     |

若只有一种容器失败，先对照它的请求过滤器、后端实例和退出回调。匿名 401、权限不足 403 和原生错误体仍要由宿主 HTTP 测试确认。

## 用一次 HTTP 调用保留原始错误

[SampleHttpTransport](src/main/java/io/ddd4j/sample/testkit/SampleHttpTransport.java) 会设置 JSON
Content-Type，再依次加入通用头和本次请求头。两组头分开传递，避免把凭据或幂等键写入公共状态。`request` 会等待异步交换完成，只用于测试线程。

```java
SampleHttpTransport.Response response = SampleHttpTransport.request(
        paymentUrl, "POST", Map.of("X-Tenant-Id", tenant),
        Map.of("Idempotency-Key", key), "{\"paidAmountCent\":1200}");
int status = response.statusCode();
String body = response.body();
```

在认证样例中还需传入该宿主的登录凭据。调用前已有中断标志时直接报告 I/O 错误。等待中断时取消交换、恢复中断标志，再抛
`IOException`。[SampleHttpTransportInterruptionTest](src/test/java/io/ddd4j/sample/testkit/SampleHttpTransportInterruptionTest.java)
检查中断语义，[SampleHttpTransportTest](src/test/java/io/ddd4j/sample/testkit/SampleHttpTransportTest.java)
检查请求传输，[HttpDeadlineTest](src/test/java/io/ddd4j/sample/testkit/http/HttpDeadlineTest.java) 的
`deadlineIncludesStreamingBody` 检查流式正文也受总时限约束。

## 用同一套订单断言接受仓储实现

宿主准备专用 MySQL
库和唯一同步提供者，创建并最终关闭事务端口。[CatalogPersistenceAssertions](src/main/java/io/ddd4j/sample/testkit/CatalogPersistenceAssertions.java)
的入口只有 `verify(transactions)`。

```mermaid
flowchart LR
    A["独立租户建档"] --> B["重复 SKU 回滚、组合条件与关联读取"]
    B --> C["两个事务同时确认支付，事件只产生一次"]
    C --> D["商品维护与分页，历史订单保留原价"]
    D --> E["充血更新和删除，拒绝旧快照"]
    E --> F["批量更新和条件删除，保留未命中行"]
    F --> G["两名操作人完成支付与履约，重放首次响应"]
    G --> H["另一租户不可见"]
```

| 验收对象     | 实际传入事务端口的位置                                                                                                  |
|--------------|-------------------------------------------------------------------------------------------------------------------------|
| 原生 MyBatis | [CatalogTradeTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java)                       |
| MyBatis-Plus | [JavalinEntryContractTest](../ddd4j-sample-javalin/src/test/java/io/ddd4j/sample/javalin/JavalinEntryContractTest.java) |
| JPA          | [NativeBasicOrderTest](../ddd4j-sample-helidon/src/test/java/io/ddd4j/sample/helidon/NativeBasicOrderTest.java)         |
| Panache      | [QuarkusCatalogHttpTest](../ddd4j-sample-quarkus/src/test/java/io/ddd4j/sample/quarkus/QuarkusCatalogHttpTest.java)     |

[R2dbcCatalogTest](../ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java)
在订阅内验证对应行为。取消用例等到主行和子行已经写入再取消，并用相同业务键验证回滚。不要给响应式路径增加阻塞桥接。
`reactiveAggregateWritesRejectStaleSnapshots` 单独检查通用更新、删除与过期快照，
`reactivePaymentSnapshotSurvivesCancellation` 检查取消后重建首次支付结果。

[CatalogMaintenanceTest](../ddd4j-sample-infrastructure-jpa/src/test/java/io/ddd4j/sample/infrastructure/jpa/CatalogMaintenanceTest.java)
单独校验 JPA 主子行和审计值。新增适配器时还要复用 `CatalogPersistenceAssertions` 检验分页、逻辑删除和并发支付，不能用只验证返回值的模拟仓储替代。

四种同步实现都要运行 `verifyRichWrites`、`verifyBatchAndConditions`、`verifyPaymentSnapshot`
。每次写入后启动另一笔事务读取，确认规格、未命中记录与订单明细。支付和履约分别使用操作人 72 与 83，`paymentSnapshot()`
必须与首次确认完整相等，当前订单仍已履约。新建测试库应包含[支付凭据迁移](../ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/V1_0_1__trade_order_payment_receipt.sql)
，缺少凭据的历史订单另按[重放限制](../ddd4j-sample-infrastructure-common/AGENTS.md#四表契约与同步入口)处理。

## 回归范围

[SampleContractAssertionsTest](src/test/java/io/ddd4j/sample/testkit/SampleContractAssertionsTest.java) 中
`bothAuthNamesExerciseAllRequestBoundaries` 核对两种引擎。下面第一条在根目录运行测试工具自己的用例，第二条选取真实仓储调用方，需
Docker。不同宿主的服务器启动、权限与清理还要查看本模块的[使用说明](README.md)和对应宿主报告。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-testkit -am verify
```

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-bootstrap,ddd4j-samples/ddd4j-sample-javalin,ddd4j-samples/ddd4j-sample-helidon,ddd4j-samples/ddd4j-sample-quarkus,ddd4j-samples/ddd4j-sample-infrastructure-r2dbc -am verify
```

## Servlet 样例如何复用测试容器

[ServletTestServer](src/main/java/io/ddd4j/sample/testkit/http/ServletTestServer.java) 只供四个 Spring MVC
样例的测试使用。它在随机端口部署调用方的 `src/main/webapp`，把测试数据库连接交给根容器。`context()` 读取根容器的交易服务和命令总线，
`mvc()` 读取子容器的控制器。不得用测试装配绕过 `web.xml`。

鉴权测试传入外层观察过滤器，并将请求限定在同一工作线程。过滤器在原生鉴权和 MVC 清理完毕后检查主体与线程状态，根路径和
`/sample` 都要经过真实请求。Tomcat 与 Spring MVC 在本工具包声明为可选依赖。使用方仅在测试作用域引用工具包和容器，WAR
不包含这些测试类。

[SpringAuthDriver](src/main/java/io/ddd4j/sample/testkit/http/SpringAuthDriver.java) 复用真实登录请求与统一响应断言。Sa-Token
传 `satoken` 头，Shiro 传会话
Cookie。先核对登录用户与授权租户，再验证只读账号的查询和写入拒绝、其他租户的拒绝、伪造用户头不改变四表审计身份、失败和退出后请求线程不残留主体。覆盖根路径与非根路径，防止在部署路径变化时绕过鉴权。

源码容器测试只说明部署描述符和当前测试类路径可用。发布前仍应检查打包后的 WAR
内容，并使用[真实请求探针](../scripts/check_catalog_trade.py)连接独立样例环境。
`python3 -B -m unittest discover -s ddd4j-samples/scripts` 仅验证探针自身的协议判断。
