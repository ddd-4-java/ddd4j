# ddd4j 示例工程

支付确认请求必须携带非空的 `Idempotency-Key`。同一次支付重试应复用原键和实付金额。缺少键返回 HTTP 400，已保存支付凭据的订单换键或改金额返回
HTTP 409。支付结果保存在订单表中。

本目录包含七种运行时，每种各有普通、CQRS、Sa-Token 和 Shiro 四个样例。Guice 搭配 Javalin。Spring 使用传统 XML 配置和 WAR
部署。所有入口复用商品目录和订单交易模型。

完整目录与依赖方向见[共享样例 COLA 目录规范](AGENTS.md#order-modules)。

<a id="runtime-lines"></a>

## 三条维护线的运行环境

同一笔订单在三线使用同一套商品、支付凭据、幂等键和租户规则。先切换到对应 JDK，再使用该分支自带的 Maven Wrapper。下面是四个 Spring MVC WAR 对应的外部容器。

| 分支 | JDK | 聚合 POM | Spring Framework | Servlet 命名空间及容器 |
| --- | --- | --- | --- | --- |
| `feature/1.0.x` | 8 | Maven 3 的 `modules` | 5.3.x | `javax.servlet`，Tomcat 9 |
| `feature/2.0.x` | 17 | Maven 3 的 `modules` | 6.2.x | `jakarta.servlet`，Tomcat 10.1 |
| `feature/3.0.x` | 21 | Maven 4 的 `subprojects` | 7.x | `jakarta.servlet`，Tomcat 11 |

1.0.x 的 `web.xml` 使用 Servlet 4.0 描述符，另两线使用 6.0 描述符。不要把不同命名空间的 WAR 和容器混用。Quarkus 下均由样例脚本管理四表，1.0.x 使用 `quarkus.hibernate-orm.database.generation=none`，另两线使用 `quarkus.hibernate-orm.schema-management.strategy=none`。Micronaut 3 的认证入口在方法拦截器，较新版本在 HTTP 过滤器，业务权限检查和请求结束后的主体恢复都需要验证。

<a id="payment-receipt"></a>

## 支付凭据与旧库升级

同一租户的一笔订单只确认一次全额付款。每次 HTTP 重试须使用原来的 `Idempotency-Key` 和金额。改键或改金额返回
409。履约或取消后重试仍返回首次确认的完整业务响应，查询订单则显示最新状态。支付重试不写回快照、不重复发布支付事件。Java
内部无请求头的简化调用以订单号为稳定请求键，HTTP 始终校验真实请求头。

| 事项       | 操作或结果                                                                                                                                                                                                                                                                                                              |
|------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 新建与升级 | 保留 [V1_0_0 四表脚本](ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/V1_0_0__catalog_trade.sql)，按顺序应用 [V1_0_1 支付凭据迁移](ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/V1_0_1__trade_order_payment_receipt.sql)。只向 `trade_order` 加三列，原有记录不回填。 |
| 由谁执行   | 同步 `CatalogDatabase.initializeSchema` 和响应式 `R2dbcTradeSession.open` 在样例专用库检查列并应用迁移。容器托管的 `managed` 入口由宿主事先迁移。已有环境先备份，暂停旧版本写入，完成迁移后再切换全部实例。不要让旧实例继续接受支付。                                                                                   |
| 三个字段   | `payment_key_hash` 保存请求键的 SHA-256 摘要。`payment_confirmed_by` 与 `payment_confirmed_time` 记录首次确认的更新审计。后续更新只改当前审计。三个字段都不出现在 HTTP 正文中。                                                                                                                                         |
| 旧数据     | 未付款订单可以正常确认。缺少凭据的历史订单只有在仍处于确认、待履约、未退款且金额一致时才沿用已有支付结果，此时无法核实历史请求键。履约或取消后缺失原凭据则返回 409。不能把最新操作人伪装成首次确认人。                                                                                                                  |
| 失败与回退 | 三列不完整或结构不符时停止初始化。回退应用时保留新增列及已记录的凭据，恢复旧写入前须评估旧版本缺少重放保护的影响。                                                                                                                                                                                                      |

从[领域指南](ddd4j-sample-domain/AGENTS.md)查看单规格商品、门店报价和订单明细如何共用模型。七种运行框架只承担接入、身份、事务资源生命周期与响应封装。

## 先区分共享模块和运行入口

`ddd4j-sample-<层名>` 是共享工件，`ddd4j-sample-<框架>[-模式]` 才是运行入口。12 个共享工件覆盖客户端、领域、应用、HTTP
适配、装配、测试和六个基础设施工件。基础设施由一份公共实现和五种数据适配组成。已有工程迁移到这条线时，移除共享坐标中的
`order-` 和 Java 包中 `sample` 后的 `order` 段，配套更新 Mapper XML 和 SPI 文件。业务类名、HTTP 路径和交易表保持原样。

- [商品交易](ddd4j-sample-domain/AGENTS.md) 使用租户隔离的四表，订单保存成交快照。
- [独立商品](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/goods/GoodsApplicationService.java) 演示单模型 CRUD
  与条件查询。内存数据不会成为下单时的可售规格。
- [授权样例](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/rbac/RbacService.java)
  支持角色关联、用户直授和撤权。详见[模块边界和调用链](AGENTS.md#order-modules)。

## 示例矩阵

本线聚合 POM 管理 40 个子模块，包含 7 个跨业务共享模块、5 个持久化实现和 28 个宿主样例。点选对应模块查看代码与运行说明。逐平台验收记录见任务报告，三线完整验收由
R14 记录。

| Runtime    | Web 接入   | 默认                                      | CQRS                                           | Sa-Token                                              | Shiro                                            | 任务             |
|------------|------------|-------------------------------------------|------------------------------------------------|-------------------------------------------------------|--------------------------------------------------|------------------|
| Spring     | Spring MVC | [默认](ddd4j-sample-spring/README.md)     | [CQRS](ddd4j-sample-spring-cqrs/README.md)     | [Sa-Token](ddd4j-sample-spring-satoken/README.md)     | [Shiro](ddd4j-sample-spring-shiro/README.md)     | S01 / R06 已验收 |
| Guice      | Javalin    | [默认](ddd4j-sample-javalin/README.md)    | [CQRS](ddd4j-sample-javalin-cqrs/README.md)    | [Sa-Token](ddd4j-sample-javalin-satoken/README.md)    | [Shiro](ddd4j-sample-javalin-shiro/README.md)    | S02 / R07 已验收 |
| Quarkus    | Quarkus    | [默认](ddd4j-sample-quarkus/README.md)    | [CQRS](ddd4j-sample-quarkus-cqrs/README.md)    | [Sa-Token](ddd4j-sample-quarkus-satoken/README.md)    | [Shiro](ddd4j-sample-quarkus-shiro/README.md)    | S03 / R08 已验收 |
| Micronaut  | Micronaut  | [默认](ddd4j-sample-micronaut/README.md)  | [CQRS](ddd4j-sample-micronaut-cqrs/README.md)  | [Sa-Token](ddd4j-sample-micronaut-satoken/README.md)  | [Shiro](ddd4j-sample-micronaut-shiro/README.md)  | S04 / R09 已验收 |
| Helidon    | Helidon    | [默认](ddd4j-sample-helidon/README.md)    | [CQRS](ddd4j-sample-helidon-cqrs/README.md)    | [Sa-Token](ddd4j-sample-helidon-satoken/README.md)    | [Shiro](ddd4j-sample-helidon-shiro/README.md)    | S05 / R10 已验收 |
| Vert.x     | Vert.x     | [默认](ddd4j-sample-vertx/README.md)      | [CQRS](ddd4j-sample-vertx-cqrs/README.md)      | [Sa-Token](ddd4j-sample-vertx-satoken/README.md)      | [Shiro](ddd4j-sample-vertx-shiro/README.md)      | S06 / R11 已验收 |
| Dropwizard | Dropwizard | [默认](ddd4j-sample-dropwizard/README.md) | [CQRS](ddd4j-sample-dropwizard-cqrs/README.md) | [Sa-Token](ddd4j-sample-dropwizard-satoken/README.md) | [Shiro](ddd4j-sample-dropwizard-shiro/README.md) | S07 / R12 已验收 |

表中的 R/S
编号对应历史平台任务。当前版本以本页商品交易启动说明和该提交的运行证据为准。三条发布线的整体验收见 [R14 实施清单](../docs/superpowers/plans/2026-10-10-three-line-product-convergence.md#r14三线存储和多平台完整验收)
。

<a id="在-20x-选择持久化实现"></a>

## 选择持久化实现

先看宿主使用的事务资源，再选对应的样例。普通、CQRS、Sa-Token 和 Shiro 四组入口遵循同一选择。响应式订单示例见 Vert.x。

| 宿主                                          | 直接依赖的订单模块                                                                           | 一次订单写入由谁提交                                                              |
|-----------------------------------------------|----------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------|
| Spring MVC、Spring 的三个专项入口、Helidon MP | [ddd4j-sample-infrastructure-jpa](ddd4j-sample-infrastructure-jpa/AGENTS.md)                 | 样例工厂创建独占的 EntityManager，JPA 资源本地事务负责提交                        |
| Quarkus                                       | [ddd4j-sample-infrastructure-panache](ddd4j-sample-infrastructure-panache/AGENTS.md)         | CDI 提供 Panache 行仓储，Narayana 管理同一笔 JTA 事务                             |
| Micronaut、Dropwizard                         | [ddd4j-sample-infrastructure-mybatis](ddd4j-sample-infrastructure-mybatis/AGENTS.md)         | 一次调用打开一个关闭自动提交的 SqlSession，订单和明细共用会话                     |
| Guice / Javalin                               | [ddd4j-sample-infrastructure-mybatisplus](ddd4j-sample-infrastructure-mybatisplus/AGENTS.md) | MyBatis-Plus 会话统一提交，Mapper 和租户范围随会话释放                            |
| Vert.x                                        | [ddd4j-sample-infrastructure-r2dbc](ddd4j-sample-infrastructure-r2dbc/AGENTS.md)             | 订阅后由 R2dbcTransactions 取得连接，提交成功才发出结果，错误或事务中取消触发回滚 |

同步宿主依赖 `ddd4j-sample-bootstrap` 和表中的一个适配器。启动时若找到零个或多个同步实现，`CatalogDatabase.open` 会报错。
Vert.x 使用 `ReactiveCatalogApi`。R2DBC 不注册同步服务。生产运行时只选对应的数据库技术。
切换数据访问方式不必迁移四表。原先只有 `ddd4j-sample-bootstrap` 的独立调用者，需要在运行时类路径增加一个同步适配器。

### 从旧版订单样例迁移

模块统一使用 `ddd4j-sample-` 前缀。下表仅列后缀。切换目录时一并修改 Maven 依赖、`-pl` 参数和外部测试资源路径。

| 原先引用                                            | 现在使用                                                                                                  |
|-----------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| `adapter`                                           | 共享 HTTP 适配为 `adapter-http`，按职责使用 `endpoint`、`response`、`jaxrs` 和 `idempotency` 子包         |
| `start`                                             | 共享启动装配为 `bootstrap`，从 `order.bootstrap` 导入 `CatalogRuntime` 或 `ReactiveCatalogRuntime`        |
| `application`                                       | 用例、执行器、投影在 `app`。只使用命令及明细输入的调用方直接依赖 `client`，保留原有 `client.command` 导入 |
| `jdbc`                                              | 公共 DDL 和行转换在 `infrastructure-common`。宿主另外选择上表的一种持久化实现                             |
| `jpa`、`mybatis`、`mybatisplus`、`panache`、`r2dbc` | 在原后缀前加 `infrastructure-`，例如 `infrastructure-mybatisplus`                                         |

`GoodsSpuQuery` 和 `TradeOrderQuery` 的包从 `io.ddd4j.sample.client.query` 分别改为 `io.ddd4j.sample.domain.goods.query`
与 `io.ddd4j.sample.domain.trade.query`。使用响应式入口时，从 `io.ddd4j.sample.adapter.http.endpoint` 导入
`ReactiveCatalogApi` 和 `ReactiveCatalogEndpoints`，由宿主调用 `ReactiveCatalogRuntime.start(R2dbcTradeSession.open())`
。已有事件发布器时作为第二个参数传入。迁移后建议先执行一次[干净构建](#回归与门禁)，清除旧包的测试字节码。

## 启动默认订单示例

七种默认入口共用同一套商品交易流程。先在专用 MySQL 8.0.16+ 实例准备一个空数据库，再为应用进程设置连接环境变量。同步宿主启动时、响应式入口首次订阅时，按同一份
DDL 补建缺失的四张业务表，保留已有数据。数据库用户需要在该示例库内建表和读写的权限。

```bash
export CATALOG_JDBC_URL='jdbc:mysql://127.0.0.1:3306/catalog_demo'
export CATALOG_DB_USER='catalog_demo'
# 将此账号的密码通过运行环境的 CATALOG_DB_PASSWORD 传入
```

| HTTP 方法 | 路径                            | 行为                                                           |
|-----------|---------------------------------|----------------------------------------------------------------|
| POST      | `/api/goods/{spuCode}`          | 建立套餐与一个或多个规格，绑定可售门店                         |
| GET       | `/api/goods/{spuCode}`          | 按商品编码读取商品及规格                                       |
| POST      | `/api/orders/{orderNo}`         | 根据门店、SKU 和购买数量计算金额，并在同一事务保存订单和行快照 |
| GET       | `/api/orders/{orderNo}`         | 按订单号读取下单时的名称、数量及单价                           |
| POST      | `/api/orders/{orderNo}/payment` | 确认支付，JSON 请求使用整数 `paidAmountCent`                   |
| POST      | `/api/orders/{orderNo}/cancel`  | 取消订单，已支付订单进入退款处理中                             |
| POST      | `/api/orders/{orderNo}/fulfill` | 确认履约完成                                                   |

### 商品维护与订单分页

下表列出普通入口的地址。[完整请求和成交价断言](ddd4j-sample-spring/README.md#用同一规格验证新旧订单)可直接在独立样例库中复现。四个
Spring WAR 的下列管理操作都使用 `/api`。其余六个 Runtime 的 CQRS 和鉴权模式将下表的 `/api` 换成 `/orders/catalog`。

| 操作   | 路径                                                | 输入或观察结果                                                        |
|--------|-----------------------------------------------------|-----------------------------------------------------------------------|
| GET    | `/api/goods?name=Lunch&page=1&size=10`              | 按名称筛选，每页最多 100 个商品，随父记录返回规格                     |
| POST   | `/api/goods/query/batch`                            | `["LUNCH","TEA"]`，批量读取当前租户可见的商品                         |
| PUT    | `/api/goods/LUNCH`                                  | `{"spuName":"Lunch set"}`                                             |
| PUT    | `/api/goods/LUNCH/sale`                             | `{"onSale":false}`，下架后不能再按该规格下单                          |
| POST   | `/api/goods/LUNCH/skus`                             | `{"skus":[{"skuCode":"S2","skuName":"Weekend","salePriceCent":900}]}` |
| PUT    | `/api/goods/LUNCH/skus/prices`                      | `{"prices":{"S1":1600,"S2":800}}`，同一商品内整批更新                 |
| DELETE | `/api/goods/LUNCH/skus/S2`                          | 移除一个规格，保留至少一个可用规格                                    |
| DELETE | `/api/goods/LUNCH`                                  | 商品及规格逻辑删除，保留订单成交明细                                  |
| GET    | `/api/orders?state=AWAITING_PAYMENT&page=1&size=10` | 从业务表读取已提交订单。CQRS 单笔详情另读显式投影                     |

Vert.x 可以单独设置 `CATALOG_R2DBC_URL=r2dbc:mysql://127.0.0.1:3306/catalog_demo`。
未配置时从 `CATALOG_JDBC_URL` 取主机、端口和库名。JDBC 专用参数不会传给响应式驱动，驱动选项请写在原生 R2DBC URL 中。
Quarkus 的 `catalog.jdbc.url`、`catalog.db.user`、`catalog.db.password` 同时供初始化和事务数据源使用。请让它们指向同一个专用库。

每次请求携带 `X-Tenant-Id`。默认入口按请求头演示租户数据隔离。商品和订单业务编码分别在租户内唯一。金额以分计。下面以 Vert.x
默认端口为例。

```bash
base=http://127.0.0.1:8084
curl -i -X POST "$base/api/goods/LUNCH" -H 'X-Tenant-Id: shop-demo' -H 'Content-Type: application/json' \
  -d '{"spuName":"午间套餐","skuCode":"LUNCH-1","skuName":"单人份","salePriceCent":1250,"shopId":7}'
curl -i -X POST "$base/api/orders/T001" -H 'X-Tenant-Id: shop-demo' -H 'Content-Type: application/json' \
  -d '{"shopId":7,"items":[{"skuCode":"LUNCH-1","quantity":2}]}'
curl -s "$base/api/orders/T001" -H 'X-Tenant-Id: shop-demo'
```

最后一个请求返回 `grossAmountCent=2500`，第一条订单明细的 `unitPriceCent=1250`。从仓库根目录执行
`python3 ddd4j-samples/scripts/check_catalog_trade.py "$base"` 可验证非 Spring 普通入口的 HTTP 流程，每次使用独立演示租户。Spring
WAR 需添加 `--spring-mvc`，见[四个 Spring 入口](#用同一笔交易检查四个-spring-入口)。

用 `-am` 从根目录打包时，上游模块显式启用的测试仍会执行，例如 MyBatis 的 MySQL 用例。已有本线依赖构件时，可以去掉 `-am`
，仅打包所选样例。

### Quarkus

Quarkus 的默认包可直接启动。

```bash
./mvnw -pl ddd4j-samples/ddd4j-sample-quarkus -am \
  -Dmaven.test.skip=true -Dmaven.javadoc.skip=true package
java -jar ddd4j-samples/ddd4j-sample-quarkus/target/quarkus-app/quarkus-run.jar
```

### Spring MVC 的四个 WAR

四个 Maven 模块同级，各自带有 `WEB-INF/web.xml`、`applicationContext.xml` 和 `spring-mvc.xml`。选一个 WAR 即可部署到[本线对应的外部 Tomcat](#runtime-lines)。容器负责端口和应用路径，Spring 负责订单服务与 MVC 请求链。无需 Spring Boot、启动类或额外的运行目录。

| 样例及部署步骤                                          | 应用内路径        | 要观察的行为                              |
|---------------------------------------------------------|-------------------|-------------------------------------------|
| [spring](ddd4j-sample-spring/README.md)                 | `/api`            | 不登录即可下单，仍要传租户和支付幂等键    |
| [spring-satoken](ddd4j-sample-spring-satoken/README.md) | `/orders/catalog` | 登录取得令牌，用 `satoken` 请求头传递     |
| [spring-shiro](ddd4j-sample-spring-shiro/README.md)     | `/orders/catalog` | 使用 Shiro 的 Servlet 会话和 `JSESSIONID` |
| [spring-cqrs](ddd4j-sample-spring-cqrs/README.md)       | `/orders/catalog` | 命令提交后，显式投影才刷新查询快照        |

例如，部署 `ddd4j-sample-spring.war` 后，Tomcat 默认上下文为 `/ddd4j-sample-spring`。若监听本机 8080，查单地址为
`http://127.0.0.1:8080/ddd4j-sample-spring/api/orders/T001`。把 WAR 部署为根应用时去掉上下文前缀。两个鉴权应用的 `/auth/login`、`/auth/me` 和 `/auth/logout` 也相对于各自的上下文。

#### 用同一笔交易检查四个 Spring 入口

使用专用测试库。在两个鉴权应用中将 `SAMPLE_TENANT_ID` 设为同一门店，默认 `shop-a`。四个应用的 `X-Tenant-Id` 使用该值。MVC
成功响应从 `data` 读取业务对象，`code=200`，创建仍返回 HTTP 201。其他 Runtime
保留原响应格式。商品和订单请求体见[普通 MVC](ddd4j-sample-spring/README.md)。为让第二步执行支付，第一步只建商品和下单。

| 顺序 | 入口     | 操作和判断依据                                                                                                           |
|------|----------|--------------------------------------------------------------------------------------------------------------------------|
| 1    | MVC      | 建立单价 1250 分的商品规格，购买两件生成 `T001`。两个创建请求都返回 201，访问 `/auth/me` 返回 404                        |
| 2    | Sa-Token | 用 `writer` 登录，带支付幂等键确认 2500 分。读取已支付订单，切换到未授权租户应返回 403                                   |
| 3    | Shiro    | 用 `alice` 登录，能读同一订单，尝试支付返回 403。两种认证均需检查退出后访问主体返回 401                                  |
| 4    | CQRS     | 首次查单返回 404，调用 `POST /orders/catalog/projections/orders/T001` 后可读到已支付状态、实付 2500 分与成交单价 1250 分 |

从仓库根目录使用[交易探针](scripts/check_catalog_trade.py)验证已部署的独立测试应用。脚本创建带随机编码的商品和两笔订单并执行调价，不能指向业务库。

```bash
python3 ddd4j-samples/scripts/check_catalog_trade.py http://127.0.0.1:8080/ddd4j-sample-spring --spring-mvc --check-legacy-routes
python3 ddd4j-samples/scripts/check_catalog_trade.py http://127.0.0.1:8080/ddd4j-sample-spring-cqrs --spring-mvc --mode cqrs
```

鉴权版先按 [Sa-Token](ddd4j-sample-spring-satoken/README.md) 或 [Shiro](ddd4j-sample-spring-shiro/README.md)
完成写账号登录。将对应请求头的完整值仅传入当前进程环境变量 `CATALOG_TEST_TOKEN`。选用相应 WAR 的根地址，参数为
`--spring-mvc --mode auth --tenant-id shop-a`，再加 `--auth-header satoken` 或 `--auth-header Cookie`。探针先核对
`/auth/me` 的租户和操作人，再执行交易。

### Javalin、Micronaut、Helidon、Vert.x 和 Dropwizard

这些入口使用本模块 JAR 和 Maven `runtime` 依赖。下面以 Vert.x 为例，将 `<version>` 换成构建产物的实际版本。

```bash
module=ddd4j-samples/ddd4j-sample-vertx
./mvnw -pl "$module" -am -Dmaven.test.skip=true -Dmaven.javadoc.skip=true \
  -DincludeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt \
  package dependency:build-classpath
java -cp "$module/target/ddd4j-sample-vertx-<version>.jar:$(cat "$module/target/runtime-classpath.txt")" io.ddd4j.sample.vertx.VertxOrderApplication
```

Vert.x 默认监听本机 8084。端口已占用时，可在 `java` 后添加 `-Dsample.port=0`，并从启动日志读取实际端口。使用上方商品和订单接口验证。

各运行时的默认入口见下表。部署 Spring WAR 时按实际上下文调整路径。

| 默认样例      | 启动主类或产物                                          | 默认端口 | 订单路径                                    |
|---------------|---------------------------------------------------------|----------|---------------------------------------------|
| Spring        | `ddd4j-sample-spring.war`                               | 容器配置 | `/ddd4j-sample-spring/api/orders/{orderNo}` |
| Guice/Javalin | `io.ddd4j.sample.javalin.JavalinSample`                 | `7000`   | `/api/orders/{orderNo}`                     |
| Quarkus       | `target/quarkus-app/quarkus-run.jar`                    | `8080`   | `/api/orders/{orderNo}`                     |
| Micronaut     | `io.ddd4j.sample.micronaut.MicronautOrderApplication`   | `8083`   | `/api/orders/{orderNo}`                     |
| Helidon       | `io.ddd4j.sample.helidon.HelidonOrderApplication`       | `8080`   | `/api/orders/{orderNo}`                     |
| Vert.x        | `io.ddd4j.sample.vertx.VertxOrderApplication`           | `8084`   | `/api/orders/{orderNo}`                     |
| Dropwizard    | `io.ddd4j.sample.dropwizard.DropwizardOrderApplication` | `8086`   | `/api/orders/{orderNo}`                     |

Dropwizard 在主类名后加 `server ddd4j-samples/ddd4j-sample-dropwizard/src/main/resources/dropwizard-order.yml`。

## 普通 DDD 示例

COLA 包分布在已有的共享模块中。HTTP 适配器把输入转换成 Cmd 和 Query。应用服务通过仓储装入聚合。报价持共享锁，支付、取消和履约先锁定当前租户可见的订单。
四条同步路径与响应式路径使用相同的订单状态转换。HTTP 成功响应必须等待数据库提交。

`domain.goods.model.GoodsSpu`、`GoodsSku`、`TradeOrder`、`TradeOrderItem` 分别对应 `goods_spu`、`goods_sku`、`trade_order`、
`trade_order_item`。四个模型使用表字段的业务名称，商品和订单额外携带各自的子项集合。 商品和订单继承 DDD4J 的
`AggregateRoot`，规格和订单明细实现 `Entity`。命令交给执行器。同步查询由查询处理器执行，响应式读取沿同一连接组装聚合。

| 现有模块                                                              | 包及职责                                                                                             |
|-----------------------------------------------------------------------|------------------------------------------------------------------------------------------------------|
| `ddd4j-sample-domain`                                                 | `domain.goods`、`domain.trade`、`domain.rbac` 各自维护领域对象和业务仓储，查询与聚合放在相同业务包下 |
| `ddd4j-sample-client`                                                 | 发布业务命令、明细输入、分页条件与响应视图，不依赖领域模型                                           |
| `ddd4j-sample-app`                                                    | 同步及响应式交易编排、命令执行、查询与投影                                                           |
| `ddd4j-sample-infrastructure-common`                                  | 共享 DDL、行与聚合转换、同步服务发现及租户作用域                                                     |
| `ddd4j-sample-infrastructure-{jpa,mybatis,mybatisplus,panache,r2dbc}` | 各自继承对应基础模块的实体和仓储，负责连接、锁定、明细与写入                                         |
| `ddd4j-sample-adapter-http`                                           | HTTP 协议适配、状态码映射和命令总线调用                                                              |
| `ddd4j-sample-bootstrap`                                              | 组装应用、适配器、四表持久化和领域事件                                                               |
| `ddd4j-sample-testkit`                                                | 共享 HTTP 测试传输和鉴权断言                                                                         |
| 28 个框架样例                                                         | 选择持久化实现和原生认证入口，将 HTTP 请求交给交易用例                                               |

```mermaid
flowchart LR
  HTTP[宿主 HTTP] --> SYNC[CatalogApi]
  HTTP --> ASYNC[ReactiveCatalogApi]
  SYNC --> SERVICE[CatalogService]
  ASYNC --> REACTIVE[ReactiveCatalogService]
  SERVICE --> RULES[GoodsSpu 与 TradeOrder]
  REACTIVE --> RULES
  SERVICE --> TX[四种同步事务实现中选一个]
  REACTIVE --> RT[R2dbcTransactions]
  TX --> DB[(商品与交易四表)]
  RT --> DB
  TX -->|提交成功| E[宿主事件发布器]
  RT -->|提交成功| E
  TX -->|异常| RB[回滚并释放资源]
  RT -->|异常或事务中取消| RB
```

### 回归与门禁

在根目录使用[本线 JDK](#runtime-lines) 和可用的 Docker 守护进程。下面的命令与 CI 共用报告检查。完整仓库构建之外，只选样例时显式展开子模块，避免只测试聚合
POM。

```bash
python3 scripts/verify-sample-persistence.py
projects=$(python3 -c 'import runpy; gate = runpy.run_path("scripts/verify-sample-persistence.py"); print(",".join(":" + name for name in gate["declared_modules"]()))')
./mvnw -B -nsu -pl "$projects" -am clean verify
python3 scripts/verify-sample-persistence.py --reports --archives
```

[共享断言](ddd4j-sample-testkit/src/main/java/io/ddd4j/sample/testkit/CatalogPersistenceAssertions.java)
在四种同步事务中验证重复规格回滚、组合条件、跨租户、成交明细和两笔并发支付。
[响应式断言](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java)
另在父子行都已写入后取消订阅，再以同一业务键写入。宿主 HTTP 测试还验证重启、投影重建和权限拒绝。缺失、跳过或失败的必需报告均阻断
CI。

### 用同一笔订单核对五种实现

在独立样例库中依次启动各默认入口。每步停止前一个进程后再切换，所有进程连接同一个库，复用同一个 `X-Tenant-Id`
。采用上面的商品和订单请求格式，规格单价 1250 分、数量 2，付款重试使用相同的 `Idempotency-Key`。

| 顺序 | 入口与操作                                | 核对结果                                                                 |
|------|-------------------------------------------|--------------------------------------------------------------------------|
| 1    | Spring MVC 建商品，Javalin 读取规格并下单 | 订单应付 2500 分，明细保留成交名称                                       |
| 2    | Quarkus 读取待付款订单并确认 2500 分      | 订单状态为 `CONFIRMED`                                                   |
| 3    | Vert.x 重试相同付款，再尝试改成 2400 分   | 原键同金额返回 200，改金额或换键返回 409                                 |
| 4    | Micronaut 履约                            | 履约状态为 `FULFILLED`                                                   |
| 5    | Helidon、Dropwizard、Spring MVC 依次读取  | 实付 2500 分，明细名称、数量和履约状态未变。更换租户查询同一单号得到 404 |

单独定位某个宿主时可以缩小构建范围。

```bash
./mvnw -pl ddd4j-samples/ddd4j-sample-quarkus -am test -DskipTests=false
./mvnw -pl ddd4j-samples/ddd4j-sample-javalin -am test -DskipTests=false
./mvnw -pl ddd4j-samples/ddd4j-sample-micronaut -am test -DskipTests=false
./mvnw -pl ddd4j-samples/ddd4j-sample-vertx -am test -DskipTests=false
./mvnw -pl ddd4j-samples/ddd4j-sample-helidon -am test -DskipTests=false
./mvnw -pl ddd4j-samples/ddd4j-sample-dropwizard -am test -DskipTests=false
```

## 商品交易专项入口

CQRS、Sa-Token 和 Shiro 各有独立入口。Spring 通过 WAR 进入容器，其他框架沿用各自的启动方式。宿主进程使用上方三个 `CATALOG_*`
数据库环境变量。业务端点使用
`/orders/catalog` 前缀，例如 `POST /orders/catalog/goods/LUNCH`。各模块的 README 提供原生入口、监听端口和其他运行参数。商品交易模式的旧订单创建路径返回
404，原生登录和退出仍按各框架说明调用。

CQRS 的写用例由各运行时的命令总线执行。订单创建后，读侧先返回 404。调用 `POST /orders/catalog/projections/orders/{orderNo}`
投影指定租户的订单后，GET 返回成交快照。此视图可从四表重新构建。重启后再次调用投影接口可恢复视图。交易事务提交后，通过各框架的
DDD4J 发布器分发进程内事件。同一订单的投影重建串行读取并发布独立查询快照。

```bash
python3 ddd4j-samples/scripts/check_catalog_trade.py http://127.0.0.1:8080/ddd4j-sample-spring-cqrs --mode cqrs --check-legacy-routes
```

认证样例通过 [RbacConfig](ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java)
初始化独立数据，各自保留登录、角色权限和退出流程。认证后使用有写权限的演示账号运行商品交易。Spring 的写账号为 `writer`，只读账号为
`alice`。其他框架的请求头和现有账号见对应模块说明。

## CQRS 命令总线

| 框架            | 命令总线                       |
|-----------------|--------------------------------|
| Spring          | SpringCommandBus               |
| Guice / Javalin | JavalinCommandBus              |
| Quarkus         | QuarkusCommandBus              |
| Micronaut       | MicronautCommandBus            |
| Helidon         | DefaultCommandBus，由 CDI 装配 |
| Vert.x          | VertxCommandBus                |
| Dropwizard      | DropwizardCommandBus           |

## Auth 示例

在上表选一个框架的 Sa-Token 或 Shiro 模块。Spring 部署 WAR，Quarkus 使用可执行包，其余框架使用模块 JAR 与 Maven
运行时依赖。启动、登录和权限示例见对应模块的 README。

业务层使用 ddd4j 的 `Subject`、`SubjectProvider` 和 `AuthRequest` 契约。各鉴权引擎的会话和权限配置由对应样例和适配层提供。

```bash
./mvnw -pl ddd4j-samples/ddd4j-sample-micronaut-satoken -am test
```

## 当前约束

- 模块清单以 `ddd4j-samples/pom.xml` 为准。Java 8 和 17 使用 Maven 3 的 `modules`，Java 21 使用 Maven 4 的 `subprojects`。
- 本目录的 Spring 样例显式装配 Spring Framework。需要 Boot 自动配置时另查外部 `ddd4j-boot` 仓库。
- Quarkus/Javalin 专属脚手架能力分别归外部 `ddd4j-quarkus`、`ddd4j-javalin`，本目录只保留可对照的业务样例。

## 历史验收记录

以下记录对应商品交易迁移前的样例。

<details>
<summary>历史验收与旧接口</summary>

已有默认模块命名为 `ddd4j-sample-<framework>`，其他三类带 `-cqrs`、`-satoken`、`-shiro`
后缀；Spring四项见[运行说明](ddd4j-sample-spring/README.md)，本批 S01 已通过独立审查。12 个共享模块不计入 28 个宿主。S01 在
Java 17
验证了 Spring 默认例的 WebMVC 和 WebFlux。两类认证例的 HTTP 证据覆盖
WebMVC。Javalin四项已通过S02审查：默认简单入口、持久CQRS、两原生认证及运行时依赖下的打包启动/关闭均有证据。认证按实际匹配路由判权，保留普通及尾斜杠URL。Quarkus四项已通过S03审查：默认沿用
`/api/orders`且不强制Bearer，CQRS有独立持久查询与同库重开，两原生认证有真实请求完成清理。Shiro保留匿名`GET /orders`
公开列表，其余受保护订单操作按原生权限控制。Micronaut运行时R09与四类样例S04均已通过审查：默认例支持直接业务调用，CQRS已验证持久失败恢复及数据库容器/应用重开，两认证例验证原生权限与线程传播清理；Helidon四入口S05也已通过审查，当前10项样例测试与46项实际main
HTTP通过，持久CQRS有数据库容器/应用同库重开证据。两原生认证的聚合结束观察通过，断连请求的精确完成关联留R14强化。Vert.x运行时R11与四类样例S06已通过独立复审：真实持久投影和原生认证完成，应用等待已进入worker及定时投影后关闭资源。Dropwizard四类样例S07已完成本地实现与验证：26项样例测试、36次生产JAR/main
HTTP和同库独立JVM恢复；独立审查已通过（C0/I0/M3），验证边界见任务报告。

共同验收：default不强制bus/ES/projection/MQ/auth；CQRS覆盖读写链和失败恢复；satoken/shiro各覆盖登录、允许/拒绝、退出失效、异常及请求结束后上下文清理。所有入口保留普通业务调用，真实平台启动与业务测试结果进入R14/R15完整28场景门禁。详见[活动计划](../docs/superpowers/plans/2026-10-10-three-line-product-convergence.md#architecture-convergence-tasks-20261118)。

### S04 Micronaut 四入口

`ddd4j-sample-micronaut`（`/api/orders` 默认无强制认证）、`ddd4j-sample-micronaut-cqrs`（显式 PostgreSQL/JPA 的
`/sample/orders`，保留内存 `/orders`）、`ddd4j-sample-micronaut-satoken`、`ddd4j-sample-micronaut-shiro` 均使用原生
Micronaut main、编译期 BeanDefinition 及共享 Order。各模块 README 说明实际端点、原生认证和事务/线程边界。S04 工程验证见
`.superpowers/sdd/2026-10-10-three-line-product-convergence/task-S04-report.md`；独立审查状态由控制器确定。

### S05 Helidon 四入口

Helidon default/cqrs/satoken/shiro 使用真实 MP/CDI/JAX-RS 主入口，复用共享 Order。default 保留 `/api/orders` 和显式
REQUIRED Bearer/支付幂等契约；CQRS 保留 `/orders` 内存 DTO，通过独立 `/sample/orders` 验证 PostgreSQL、R10
Runner、失败恢复和重开；两认证入口使用原生会话/权限及同步生命周期。各模块 README 说明真实边界，工程证据位于
`.superpowers/sdd/2026-10-10-three-line-product-convergence/task-S05-report.md`，独立接受由控制器确认。

### S06 Vert.x 四入口

Vert.x default/cqrs/satoken/shiro 均提供 native main 与同源 callable lifecycle。default 主入口无强制认证并保留原 REQUIRED
router；CQRS 主入口在既有 `/orders` 五字段契约下复用共享 Order/JDBC/Outbox、R11 源感知 Runner 与持久查询；两认证入口使用真实
Sa-Token/Shiro worker 作用域。详见四模块 README 和
`.superpowers/sdd/2026-10-10-three-line-product-convergence/task-S06-report.md`
；S06已通过独立审查及Fix1复审（C0/I0/M0）。关闭先停止准入和后续定时任务，等待已进入的业务/完整投影，再释放资源；初轮1,329项与修复后受影响32项分时记录，详见报告。

R13 验收时，用户确认没有业务项目使用当时清单中的 14 个旧 CQRS
和平台投影坐标。样例和独立消费者验证了当时保留的构件、API、配置及数据格式，覆盖范围为样例和兼容性测试。现行构件状态见 [R15 实施清单](../docs/superpowers/plans/2026-10-10-three-line-product-convergence.md#r15退出旧实现模块并保持可回退交付)。

### Dropwizard 四入口（S07）

- [default](ddd4j-sample-dropwizard/README.md)：共享 Order 直接业务，默认无需认证，保留显式 Bearer。
- [cqrs](ddd4j-sample-dropwizard-cqrs/README.md)：旧 memory API 与独立持久 `/sample/orders`，原生 Bundle/Managed。
- [satoken](ddd4j-sample-dropwizard-satoken/README.md)：原生 Sa-Token 凭证、权限、会话及请求作用域。
- [shiro](ddd4j-sample-dropwizard-shiro/README.md)：原生 Shiro Realm、权限、会话及请求作用域。

### 2026-11-18 R13 兼容验收

当时 Java 17 的旧、新、混合及单旧坐标构成的 35 个独立消费者均通过构建。验收覆盖冻结的旧客户端、当时的原生装配和七平台旧实现的续写与回退。独立审查
C0/I0/M2，核验了产物来源和冻结输入。当时共有七个 runtime 实现，另有一个 runtime-testkit。随后 R14
在投影坐标退役前完成了三线独立消费者复验。真实后端矩阵和远端 CI 的当前状态见 R14。此次历史验收详见活动计划 R13、
`task-R13-report.md`、`task-R13-review.md` 和 `R13-evidence/controller-verification.json`。

</details>
