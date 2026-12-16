# ddd4j-sample-javalin

Guice / Javalin 在三条维护线均使用 [ddd4j-sample-infrastructure-mybatisplus](../ddd4j-sample-infrastructure-mybatisplus/AGENTS.md)
。普通、CQRS、Sa-Token、Shiro 四组入口采用相同的持久化实现。

## 当前商品交易入口

此模块以 普通 DDD 方式运行共享商品交易。先按[示例总览](../README.md#启动默认订单示例)配置 MySQL。以下命令从仓库根目录运行，使用实际
Maven 版本替换 `<version>`。

```bash
module=ddd4j-samples/ddd4j-sample-javalin
./mvnw -pl "$module" -am -DskipTests -Dmaven.javadoc.skip=true -DincludeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt package dependency:build-classpath
java -cp "$module/target/ddd4j-sample-javalin-<version>.jar:$(cat "$module/target/runtime-classpath.txt")" io.ddd4j.sample.javalin.JavalinSample
```

业务请求携带 `X-Tenant-Id`。商品地址为 `/api/goods/{spuCode}`，订单地址为 `/api/orders/{orderNo}`。支付、取消和履约分别使用订单子路径
`/payment`、`/cancel`、`/fulfill`。支付请求必须提供非空 `Idempotency-Key`，重试时复用原键和实付金额。

Javalin
组件测试单独注册商品路由。单规格商品仍用 [GoodsSpu](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSpu.java)
和 [GoodsSpuQuery](../ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/query/GoodsSpuQuery.java)。[GoodsApplicationService](../ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/goods/GoodsApplicationService.java)
在调用范围内绑定内存仓储。HTTP 请求的库存映射到限量规格，售价按元与分精确转换。删除后可读取 `DELETED`。这些独立数据不会成为门店成交报价。

<details>
<summary>历史记录，旧商品模型、仓储和装配方式均已退役</summary>

> 本节仅记录迁移前的目录、接口和启动流程。原独立商品聚合及其查询、仓储已移除。新项目请按上方当前入口接入同一套商品模型。

## 默认商品交易入口

样例通过共享 DDL 补建专用 MySQL
库中缺少的四张表。应用随后提供商品、规格、订单及成交明细的读写示例。[商品交易的数据库配置、四个接口与验证命令](../README.md#启动默认订单示例)。

## 兼容订单入口与组件示例

显式调用 `JavalinSample.startBasic(port)`，装配共享 Order，并关闭认证。该入口使用内存存储，无需登录、CommandBus、事件存储、投影调度或
MQ。历史 `start(int)` 入口提供演示 Bearer 认证。`startJdbc(int, JdbcOrderSampleRuntime)` 接收已启动的 JDBC
运行实例，关闭应用句柄时一并停止 Outbox 工作器。

`JavalinBasicContractTest` 通过真实匿名 HTTP 请求验证订单创建、添加订单行、支付和查询。`JavalinJdbcOrderIntegrationTest` 使用
PostgreSQL 验证持久化、发布重试和支付幂等。

本模块包含两种 DDD 建模示例。兼容入口运行 **Order 充血模型**。单独装配 `GoodsController` 和商品仓储即可运行 **Goods
Model/Query**，现有 `GoodsControllerTest` 演示了这组装配。

## 🎯 示例目标

本示例同时演示三件事：

1. **Javalin SPI 注入**：保留最小启动示例，4 个核心 SPI 手动注入到 `BaseContext`。
2. **第二轨（充血模型）**：Order 聚合根 + OrderRepository + OrderEvent。
3. **第三轨（Model/Query）**：Goods PO + GoodsQuery + GoodsRepository（实现 RichRepository）。

## 🚀 启动方式

```bash
mvn compile exec:java -Dexec.mainClass=io.ddd4j.sample.javalin.JavalinSample
```

默认应用监听端口 **7000**。从仓库根目录运行商品交易验收。

```bash
python3 ddd4j-samples/scripts/check_catalog_trade.py http://localhost:7000
```

## 🔑 SPI 注入机制

下方是已退役的启动片段。当前商品组件通过应用服务在调用期间绑定仓储，禁止全局注册。

```java
public static void main(String[] args) {
    // 1. 业务方自己准备 4 个 SPI 实例
    DomainEventPublisher domainEventPublisher = new NoOpDomainEventPublisher();
    MQEventPublisher mqEventPublisher = new NoOpMQEventPublisher();
    SubjectProvider subjectProvider = new AnonymousSubjectProvider();
    I18nProvider i18nProvider = new GuiceI18nProvider();

    // 2. 启动前一次性把 SPI 注入到 JVM 级 BaseContext
    BaseContext.inject(SpiKeys.DOMAIN_EVENT_PUBLISHER, DomainEventPublisher.class, domainEventPublisher);
    BaseContext.inject(SpiKeys.MQ_EVENT_PUBLISHER, MQEventPublisher.class, mqEventPublisher);
    BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, subjectProvider);
    BaseContext.inject(SpiKeys.I18N_PROVIDER, I18nProvider.class, i18nProvider);

    // 3. 此处仅记录历史订单装配
    RepositoryRegistry.register(Order.class, new InMemoryOrderRepository());

    // 4. 启动 Javalin
    Javalin app = Javalin.create(config -> {
        config.routes.apiBuilder(() -> {
            orderController.routes();
            goodsController.routes();
        });
    });
    app.start(7000);
}
```

业务方代码内部统一通过 `io.ddd4j.core.context.Contexts.inject(...)` 查找 SPI， **零框架耦合**：

```java
DomainEventPublisher publisher = Contexts.injectOrThrow(
        SpiKeys.DOMAIN_EVENT_PUBLISHER, DomainEventPublisher.class);
```

## 🤔 为什么不需要 ddd4j-runtime-javalin 模块

把 SPI 注入到 `BaseContext` 这件事，本质上就是 4 行 `BaseContext.inject(...)` 调用。
任何基于 Javalin 的工程都可以在自己的 main 方法里完成，没有必要、也不应该有专门模块。

| 框架        | 是否有 DI 容器             | 是否有 ddd4j runtime 模块     | SPI 注入方式                                  |
|-------------|----------------------------|-------------------------------|-----------------------------------------------|
| Spring      | 有（`ApplicationContext`） | 有（`ddd4j-runtime-spring`）  | 容器启动期扫描 `@Bean` 注入                   |
| Quarkus     | 有（CDI）                  | 有（`ddd4j-runtime-quarkus`） | CDI Observer 启动期注入                       |
| Guice       | 有（`Injector`）           | 有（`ddd4j-runtime-guice`）   | `GuiceRuntimeModule#configure` 注入           |
| **Javalin** | **无**                     | **无**                        | **业务方在 main 里手动 `BaseContext.inject`** |

Spring / Quarkus / Guice 需要独立 runtime 模块，因为它们要在容器启动期 **反射拿 SPI Bean**；
Javalin 不存在容器抽象，所以也省掉了这一层。

## 旧组件的路由速查

### 第二轨：Order 充血模型（`/api/orders`）

| HTTP   | 路径                            | 用途           |
|--------|---------------------------------|----------------|
| `POST` | `/api/orders`                   | 创建草稿订单   |
| `POST` | `/api/orders/{id}/lines`        | 添加订单行     |
| `POST` | `/api/orders/{id}/pay`          | 支付订单       |
| `POST` | `/api/orders/{id}/ship`         | 发货订单       |
| `POST` | `/api/orders/{id}/cancel`       | 取消订单       |
| `GET`  | `/api/orders/{id}`              | 按 ID 查询     |
| `GET`  | `/api/orders/by-no?orderNo=xxx` | 按订单编号查询 |

### 原第三轨（旧模型已退役）（`/api/goods`）

以下路由由单独装配的 `GoodsController` 提供。在本模块执行 `mvn -Dtest=GoodsControllerTest test` 可运行其 HTTP 用例。

| HTTP     | 路径                                                | 用途         |
|----------|-----------------------------------------------------|--------------|
| `POST`   | `/api/goods`                                        | 创建商品     |
| `PUT`    | `/api/goods/{id}`                                   | 更新商品     |
| `PUT`    | `/api/goods/{id}/status?status=ON_SALE`             | 调整商品状态 |
| `DELETE` | `/api/goods/{id}`                                   | 软删除商品   |
| `GET`    | `/api/goods/{id}`                                   | 按 ID 查询   |
| `GET`    | `/api/goods/by-code?code=SKU-001`                   | 按编码查询   |
| `GET`    | `/api/goods/page?current=1&size=10&nameLike=iPhone` | 充血分页查询 |
| `GET`    | `/api/goods/list?status=ON_SALE`                    | 充血列表查询 |
| `GET`    | `/api/goods/count?status=ON_SALE`                   | 充血计数     |

## 🧪 curl 示例

### 第二轨：Order 充血模型

```bash
# 1. 创建草稿订单（业务规则：订单从草稿开始）
curl -X POST http://localhost:7000/api/orders \
     -H "Content-Type: application/json" \
     -d '{"orderNo":"O-2026-0001","buyerId":"U-1001","buyerName":"Alice"}'

# 2. 添加订单行（仅 DRAFT 状态可执行；业务不变量下沉到 Order 聚合内）
curl -X POST http://localhost:7000/api/orders/{orderId}/lines \
     -H "Content-Type: application/json" \
     -d '{"goodsId":"P-001","goodsName":"iPhone 15","quantity":2,"unitPrice":5999.00}'

# 3. 支付订单（状态机迁移 DRAFT → PAID；自动发布 OrderPaidEvent）
curl -X POST http://localhost:7000/api/orders/{orderId}/pay \
     -H "Idempotency-Key: sample-order-payment"

# 4. 发货订单（状态机迁移 PAID → SHIPPED）
curl -X POST http://localhost:7000/api/orders/{orderId}/ship

# 5. 取消订单（任意状态可取消，但 SHIPPED 状态不允许）
curl -X POST http://localhost:7000/api/orders/{orderId}/cancel

# 6. 按 ID 查询
curl http://localhost:7000/api/orders/{orderId}

# 7. 按订单编号查询
curl "http://localhost:7000/api/orders/by-no?orderNo=O-2026-0001"
```

> 所有 Order 操作都通过 `Order.draft()` / `order.addLine()` / `order.pay()` 等 **充血方法**完成；
> 状态机、不变量、领域事件全部在 `Order` 聚合内，控制器只做"HTTP → 应用服务"翻译。

### 原第三轨（旧模型已退役）

```bash
# 1. 创建商品
curl -X POST http://localhost:7000/api/goods \
     -H "Content-Type: application/json" \
     -d '{"code":"SKU-001","name":"iPhone 15","price":5999.00,"stock":100}'

# 2. 更新商品
curl -X PUT http://localhost:7000/api/goods/1001 \
     -H "Content-Type: application/json" \
     -d '{"name":"iPhone 15 Pro","price":7999.00}'

# 3. 调整商品状态（上架）
curl -X PUT "http://localhost:7000/api/goods/1001/status?status=ON_SALE"

# 4. 软删除
curl -X DELETE http://localhost:7000/api/goods/1001

# 5. 按 ID 查询
curl http://localhost:7000/api/goods/1001

# 6. 按编码查询
curl "http://localhost:7000/api/goods/by-code?code=SKU-001"

# 7. 充血分页查询（Query 直接绑定 page/list/count/orderBys/nameLike/status/priceMin/priceMax）
curl "http://localhost:7000/api/goods/page?current=1&size=10&nameLike=iPhone&orderBys=price_DESC"

# 8. 充血列表查询（按状态过滤）
curl "http://localhost:7000/api/goods/list?status=ON_SALE&priceMin=1000"

# 9. 充血计数
curl "http://localhost:7000/api/goods/count?status=ON_SALE"
```

> 原第三轨的轻量 PO 已退役。当前应用服务通过商品聚合的行为创建新快照，然后调用充血更新。

## 🚄 双轨对比

| 维度          | 第二轨：Order                                                       | 第三轨：Goods                               |
|---------------|---------------------------------------------------------------------|---------------------------------------------|
| 聚合根        | `Order extends AggregateRoot` 充血方法                              | `Goods extends AggregateRoot` 纯 PO         |
| 状态机        | DRAFT → PAID → SHIPPED / CANCELLED                                  | 无（status 字段由服务设置）                 |
| 业务不变量    | 在 `addLine`/`pay`/`ship`/`cancel` 内校验                           | 在 `GoodsApplicationService` 内校验         |
| 领域事件      | 5 个 `DomainEvent`（OrderCreated/LineAdded/Paid/Shipped/Cancelled） | 无                                          |
| Model/PO 分离 | 有：`Order` ↔ `OrderPO`/`OrderLinePO`                               | 无：Goods 本身就是 PO                       |
| 仓储          | 普通 `Repository`                                                   | `RichRepository`（支持充血查询）            |
| 查询方式      | 按 ID / 按业务键                                                    | `GoodsQuery#page()/#list()/#count()/#one()` |
| 适用场景      | 业务规则复杂、状态迁移多                                            | 简单 CRUD、读多写少                         |

## 📁 项目结构

```
ddd4j-sample-javalin/
├── pom.xml                              # 仅依赖 ddd4j-core + ddd4j-kit + javalin + jackson + lombok
└── src/main/java/io/ddd4j/sample/javalin/
    ├── JavalinSample.java               # 启动类（main + SPI 注入 + 仓储注册 + Javalin 启动）
    ├── spi/                             # 4 个 SPI 示例实现（NoOp / Anonymous / DefaultI18n）
    │   ├── AnonymousSubjectProvider.java
    │   ├── NoOpDomainEventPublisher.java
    │   └── NoOpMQEventPublisher.java
    ├── order/                           # 第二轨：Order 充血模型
    │   ├── domain/
    │   │   ├── model/
    │   │   │   ├── Order.java           # 聚合根（含 addLine/pay/ship/cancel 充血方法）
    │   │   │   ├── OrderLine.java       # 订单行实体
    │   │   │   ├── OrderStatus.java     # 生命周期枚举
    │   │   │   └── Money.java           # 金额值对象
    │   │   ├── event/
    │   │   │   ├── OrderCreatedEvent.java
    │   │   │   ├── OrderLineAddedEvent.java
    │   │   │   ├── OrderPaidEvent.java
    │   │   │   ├── OrderShippedEvent.java
    │   │   │   └── OrderCancelledEvent.java
    │   │   └── repository/OrderRepository.java
    │   ├── application/OrderApplicationService.java
    │   ├── infrastructure/
    │   │   ├── OrderPO.java             # 持久化对象（Model/PO 分离）
    │   │   ├── OrderLinePO.java
    │   │   └── InMemoryOrderRepository.java   # 实现 Repository + DomainObjectMapper
    │   └── web/OrderController.java     # 7 个 Javalin 路由
    └── goods/                         # 第三轨：Goods Model/Query
        ├── domain/
        │   ├── Goods.java             # 轻量 PO（@Data + Lombok）
        │   ├── GoodsId.java           # 标识值对象
        │   ├── GoodsStatus.java       # 状态枚举
        │   ├── GoodsRepository.java   # 普通 Repository
        │   └── GoodsQuery.java        # 充血查询对象（继承 Query<Goods>）
        ├── application/GoodsApplicationService.java
        ├── infrastructure/InMemoryGoodsRepository.java   # 实现 RichRepository
        └── web/GoodsController.java   # 9 个 Javalin 路由
```

4 个 SPI 文件位于 `spi/` 包下，均为 **示例实现**（NoOp / Anonymous），
真实业务应替换为：

- `DomainEventPublisher` → Guava EventBus / Reactor Sinks / Akka Actor
- `MQEventPublisher` → ddd4j-mq-kafka / ddd4j-mq-rabbitmq 等
- `SubjectProvider` → ddd4j-auth-javalin（与 Sa-Token/Shiro 集成）
- `I18nProvider` → 基于 ResourceBundle 的国际化实现

## 🔗 相关示例

| 示例                                                            | 演示内容                                            |
|-----------------------------------------------------------------|-----------------------------------------------------|
| 外部 `ddd4j-boot-samples/ddd4j-boot-sample-order`               | Spring Boot 共享 Order 应用（DDD/CQRS/Bearer/幂等） |
| [ddd4j-sample-quarkus](../ddd4j-sample-quarkus)                 | Quarkus 完整业务（CDI 启动期注入 SPI）              |
| [ddd4j-sample-javalin-satoken](../ddd4j-sample-javalin-satoken) | Javalin + Sa-Token 鉴权                             |
| [ddd4j-sample-javalin-shiro](../ddd4j-sample-javalin-shiro)     | Javalin + Shiro 鉴权                                |
| [ddd4j-sample-javalin-cqrs](../ddd4j-sample-javalin-cqrs)       | Javalin CQRS 对照示例                               |

## 📄 相关文档

- [ddd4j 主仓库](https://github.com/redacted-legacy-family/ddd4j)
- [`BaseContext` SPI 注入文档](../../ddd4j-core/src/main/java/io/ddd4j/core/context/BaseContext.java)
- [`Contexts` 门面查找文档](../../ddd4j-core/src/main/java/io/ddd4j/core/context/Contexts.java)
- [`SpiKeys` SPI 约定 key](../../ddd4j-core/src/main/java/io/ddd4j/core/constant/SpiKeys.java)
- [`RepositoryRegistry` 仓储注册表](../../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/RepositoryRegistry.java)

</details>
