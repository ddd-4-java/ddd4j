# ddd4j-samples 开发指南

**普通单表业务从一个空仓储开始。多表订单只为必须一起成立的业务规则增加代码。** 先选一个问题，再沿源码读到事务结束。业务语义以 `feature/2.0.x` 为准。三线的 JDK、容器和 Maven 模型见[运行环境](README.md#runtime-lines)。

| 你要做什么                                     | 建议从哪里读起                                                                                        |
|------------------------------------------------|-------------------------------------------------------------------------------------------------------|
| 新建模块、移动类或切换存储                     | [共享样例 COLA 目录规范](#order-modules) → [依赖与宿主](#hosts)                                       |
| 按配置编码查一条记录，改值并保存               | [最小 CRUD 示例](#minimal-crud) → [注册与反查](#registry)                                             |
| 新增一个聚合及其查询条件                       | [聚合边界](#aggregate) → [声明业务 Query](#query) → [选择实体基类](#rows) → [仓储继承](#repositories) |
| 分页查技师，按需带出预约，或者一次读出完整订单 | [批量关联与不可变聚合](#relations)                                                                    |
| 处理并发支付、失败回滚或跨租户读取             | [事务和租户](#transactions) → [支付确认时序](#payment) → [投影可见性](#projection)                    |
| 为同一业务更换数据访问方式或运行框架           | [宿主选择](#hosts) → [七种 Runtime 的源码入口](#runtime-entries) → [验收清单](#verification)          |

两组示例各有用途。[工单查询契约](../ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatisplus/repository/WorkorderQueryContractTest.java)
是基础模块中的真实测试，用配置和技师解释最小写法。
[商品交易](../docs/superpowers/specs/2026-11-25-catalog-trade-sample.md) 是可启动的样例，用同一套商品、订单、成交快照和支付规则对照五种持久化与七种宿主。
前者的配置表、技师表及预约表只在测试中使用。运行商品交易使用 [MySQL 四表脚本及首次支付凭据迁移](ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/)。

<a id="order-modules"></a>

## 共享样例 COLA 目录规范（强制）

先确定代码承担的业务职责，再决定模块。共享层采用平铺的 Maven 模块， **目录名、聚合 POM 的 `module` 或 `subproject`、子 POM 的 artifactId、BOM
的坐标必须一致**。统一前缀为 `ddd4j-sample-`，只有基础设施层按存储技术继续细分。Java 根包为 `io.ddd4j.sample`
。依赖方向由生产代码决定，测试作用域的装配不能带到生产类路径。

```text
ddd4j-samples/
├── ddd4j-sample-client                    client.command、client.query、client.vo
├── ddd4j-sample-domain                    domain.goods / domain.trade / domain.rbac
├── ddd4j-sample-app                       app / executor / projection / integration / goods / rbac
├── ddd4j-sample-adapter-http              adapter.http
├── ddd4j-sample-infrastructure-common     infrastructure / goods / rbac
├── ddd4j-sample-infrastructure-jpa        infrastructure.jpa
├── ddd4j-sample-infrastructure-mybatis    infrastructure.mybatis
├── ddd4j-sample-infrastructure-mybatisplus  infrastructure.mybatisplus
├── ddd4j-sample-infrastructure-panache    infrastructure.panache
├── ddd4j-sample-infrastructure-r2dbc      infrastructure.r2dbc
├── ddd4j-sample-bootstrap                 bootstrap / rbac / auth
├── ddd4j-sample-testkit                   testkit
└── ddd4j-sample-{宿主}[-{模式}]                 七种 Runtime 共 28 个独立宿主
```

### 一套共享层怎样容纳三种业务

模块名描述职责，业务对象名保留含义。订单仍叫 `TradeOrder`，商品交易的报价仍由 `GoodsSpu` 和 `GoodsSku`
提供。新业务先在对应层增加业务包。切换鉴权方式或持久化技术时，复用这些对象和用例，保持 12 个共享工件、28 个宿主。

| 变更                           | 从哪里开始                                                                                                                                                                                                                                                                                                                                                                      | 由谁完成                                                                                                                                  |
|--------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------|
| 修改用户、角色、权限或授权关系 | [User](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/rbac/model/User.java)、[Role](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/rbac/model/Role.java)、[Permission](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/rbac/model/Permission.java)                                                                                                 | 领域层持有身份和关联，[RbacService](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/rbac/RbacService.java) 通过三个仓储端口计算权限。  |
| 修改示例账户或仓储生命周期     | [RbacConfig](ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java) 和 [三种内存仓储](ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/rbac)                                                                                                                                                                       | 启动时为每个应用单独建仓储。宿主的容器或启动对象持有实例，登录凭据、令牌和请求上下文由实际后端处理。                                      |
| 调整独立商品 CRUD              | [GoodsSpuQuery](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/query/GoodsSpuQuery.java)、[GoodsApplicationService](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/goods/GoodsApplicationService.java)、[InMemoryGoodsSpuRepository](ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/goods/InMemoryGoodsSpuRepository.java) | 查询期间通过 `RepositoryRegistry.withRepository` 绑定当前实例，正常退出与抛错都恢复原绑定。独立商品没有门店报价，交易用例只使用四表目录。 |

**从登录追到授权。** Javalin Sa-Token
用 [AuthModule](ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/config/AuthModule.java)
中的三个仓储端口，`initRbacData` 为用户分配角色 ID，再通过角色取权限 ID。Javalin Shiro 的 `initSeedData`
按编码授权，还允许用户直接持有权限。Quarkus
的 [Sa-Token 生命周期](ddd4j-sample-quarkus-satoken/src/main/java/io/ddd4j/sample/quarkus/satoken/start/config/RbacLifecycle.java)
和 [Shiro 生命周期](ddd4j-sample-quarkus-shiro/src/main/java/io/ddd4j/sample/quarkus/shiro/start/config/RbacLifecycle.java)
使用同一份 `reset` 数据。角色 ID
与编码可能相同，必须按授权来源分别查找。[SharedRbacTest](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/rbac/SharedRbacTest.java)
让普通用户的角色 ID 恰好等于管理员的角色编码，同时检查撤权、停用和实例隔离。

**安装哪种后端由宿主决定。** Dropwizard、Helidon、Micronaut、Vert.x 的简化账户由 `tradeAccounts()`
创建，[SaTokenSession](ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/SaTokenSession.java)
管理会话与组件恢复，[TradeRealm](ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/TradeRealm.java) 交给
Shiro 验证凭据。Spring 的无鉴权、Sa-Token、Shiro、CQRS 是四个独立的 XML WAR，只有两个鉴权入口调用 `springAccounts`。共享模块中的框架
API 为 `provided`，宿主只装配所选后端。

**改路径先区分资源。** 默认 Quarkus 的交易 API 使用 Panache。`sample.goods.standalone=true`
只在构建期选中独立商品资源和对应的 [GoodsConfig](ddd4j-sample-quarkus/src/main/java/io/ddd4j/sample/quarkus/start/config/GoodsConfig.java)
。Javalin 的组件测试单独注册商品路由，普通应用启动不将演示仓储写入全局注册表。Javalin 的商品请求共享字段和 JSON 访问器，普通版只为
`toString()`
保留圆括号格式，鉴权版沿用方括号。见 [普通版请求契约](ddd4j-sample-javalin/src/test/java/io/ddd4j/sample/javalin/PlainJavalinDtoContractTest.java)
。禁止在宿主里再建 `goods.domain`、`rbac.service` 或 `RbacConfig` 的副本。

下面的箭头表示共享模块间的直接生产依赖。具体的技术实现由宿主选择。每个实现还要依赖同名的 `ddd4j-data-*` 基础工件。图中省略框架通用依赖。

```mermaid
flowchart TD
    H[宿主] --> S[bootstrap]
    H --> P[选用的 infrastructure 技术实现]
    S --> A[adapter-http]
    S --> C[infrastructure-common]
    A --> B[app]
    B --> K[client]
    B --> D[domain]
    P --> C
    C --> D
    T[testkit] --> D
    S -. 仅测试 .-> T
    S -. 仅测试 .-> M[MyBatis 和 R2DBC]
```

### 五种基础设施实现的内部目录

`infrastructure-common` 在 `io.ddd4j.sample.infrastructure` 根包维护 `CatalogDatabase`、`CatalogSchema`、`CatalogRows`
。四表脚本只在它的 `src/main/resources/db/catalog-trade/` 保存一份。每个技术子包由同名技术模块持有，禁止将实现类放进 common
再让其他适配器间接引用。

以 [MyBatis-Plus](ddd4j-sample-infrastructure-mybatisplus/AGENTS.md) 的订单写入为例，下图只展开订单部分。商品聚合沿用同样的目录。

```text
ddd4j-sample-infrastructure-mybatisplus/
└── src/main/
    ├── java/io/ddd4j/sample/infrastructure/mybatisplus/
    │   ├── MybatisPlusTradeSession.java
    │   ├── entity/
    │   │   ├── TradeOrderPO.java
    │   │   └── TradeOrderItemPO.java
    │   ├── mapper/
    │   │   ├── TradeOrderMapper.java
    │   │   └── TradeOrderItemMapper.java
    │   └── repository/
    │       ├── MybatisPlusTradeOrderRepository.java
    │       └── impl/MybatisPlusTradeOrderRepositoryImpl.java
    └── resources/META-INF/services/io.ddd4j.sample.infrastructure.CatalogDatabase$Adapter
```

| 位置               | 放什么                                                       | 各技术的差异                                                                             |
|--------------------|--------------------------------------------------------------|------------------------------------------------------------------------------------------|
| 技术包根目录       | `XxxTradeSession` 绑定租户、事务和仓储，负责结束时释放资源   | 四种同步实现提供上图的 SPI 文件。R2DBC 由宿主显式装配，订阅时获取连接                    |
| `entity/`          | 商品、规格、订单和订单明细各一个行对象                       | JPA、Panache 用 `Entity` 后缀，其余用 `PO`。按[基础实体选择表](#rows)处理主键和审计      |
| `mapper/`          | MyBatis、MyBatis-Plus 的表级映射                             | 仅这两种实现需要此目录。Panache 的 `GoodsSpuRows` 与 `TradeOrderRows` 放在 `repository/` |
| `repository/`      | 每个聚合一个仓储接口，同时继承领域端口和本技术的聚合仓储接口 | 同步四套实现使用同步端口，R2DBC 使用响应式端口。规格和订单明细随所属聚合一起保存         |
| `repository/impl/` | 继承本技术的 `BaseRepositoryImpl` 并实现上层仓储接口         | 按需补充行转换、明细批量装配和持锁读取，支付、取消和履约判断归聚合                       |

例如 [MybatisPlusTradeOrderRepository](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/MybatisPlusTradeOrderRepository.java)
同时继承 `TradeOrderRepository` 和
`MybatisAggregateRepository`。[实现类](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusTradeOrderRepositoryImpl.java)
沿用基础仓储的 CRUD。新增聚合时，先定义领域端口和业务 Query，再选择这里所需的文件，避免复制订单专用的锁和明细逻辑。

### 从领域行为追到存储

| 需求                 | 代码入口                                                                 | 必须成立的行为                                                                                                 |
|----------------------|--------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------|
| 单规格商品和门店目录 | [商品包](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods) | 共用商品、规格、查询和仓储契约。限量草稿保留独立接口的库存、元转分及状态规则。门店报价只来自已审核的在售商品。 |
| 成交和后续变更       | [交易包](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade) | 订单持有成交明细，查询、履约和支付重试均不得读取目录现价。                                                     |
| 账号和授权           | [授权包](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/rbac)  | 接收更新命令，区分未提供字段和显式空集合。先判断账户、角色和权限的有效性，再合并独立直授。                     |

在同步事务内，`session.goods().lockByCode(code).changePrices(prices).update()` 会通过本次绑定的商品仓储同步父子表。删除同样调用聚合的
`delete()`。读取后长期持有的商品可能已经过期，发生冲突应重新读取并根据新状态重新判断。R2DBC
直接组合返回的发布者，禁止把响应式仓储装成线程局部的同步仓储。完整约束和失败路径见[领域指南](ddd4j-sample-domain/AGENTS.md)。

### 新增代码时如何归位

1. **公开输入和领域查询分开。** [client](ddd4j-sample-client/AGENTS.md) 独立提供命令、明细输入、传输分页参数和响应视图。客户端无需引入订单聚合。继承
   `Query<TradeOrder>`
   的 [TradeOrderQuery](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/query/TradeOrderQuery.java)
   随订单聚合放在 `domain.trade.query`，仓储和处理器引用同一个类型。聚合不依赖 client、app、适配器或存储实现。
2. **应用层围绕一个用例组织事务。** [同步服务](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) 通过
   `TradeSession.Transactions`
   调用仓储。[响应式服务](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/ReactiveCatalogService.java)
   通过 [ReactiveTradeSession](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/ReactiveTradeSession.java)
   取得同一事务中的两个响应式仓储。两者共用聚合决策，提交成功才通知。app 禁止导入具体 ORM、连接和 HTTP 类型。
3. **协议适配放在
   adapter。** [CatalogApi](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java)
   和 [ReactiveCatalogApi](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)
   绑定输入、分派命令并返回 `Reply`。鉴权、路由、调用时机和最终订阅属于宿主。支付金额校验与状态转换仍由订单聚合决定。
4. **技术细节止于 infrastructure。** [common](ddd4j-sample-infrastructure-common/AGENTS.md) 维护四表
   DDL、行转换与同步提供者发现。五个实现分别复用本技术的实体基类、聚合仓储与 `BaseRepositoryImpl`
   。只为资源绑定、加锁、明细恢复等差异补代码，禁止在这里放命令执行器、应用服务和 HTTP 入口。R2DBC 只取共享表定义和行契约，不能注册同步
   SPI。
5. **组合与验证分开。** [bootstrap](ddd4j-sample-bootstrap/AGENTS.md) 提供公共装配，生产依赖不预选持久化技术。同步宿主只装入一个
   SPI 提供者，Vert.x 将响应式交易会话传给 `ReactiveCatalogRuntime`。MyBatis 和 R2DBC 在 bootstrap
   中仅作跨层测试依赖。[testkit](ddd4j-sample-testkit/AGENTS.md) 提供可复用断言，不参与生产启动。

例如新增支付规则时，先在 `TradeOrder` 表达允许的转换和拒绝条件。请求字段变化才调整 client 与
adapter。需要额外持锁读取时，先改领域端口，再在选用的基础设施实现中处理。只增加一种宿主时复用这条链，在宿主验证相同订单的金额、错误响应、租户边界、回滚与重试结果。

改目录时同步维护 [聚合 POM](pom.xml)、[BOM](../ddd4j-bom/pom.xml)、宿主依赖、SPI
描述符、共享测试资源路径和[持久化门禁](../scripts/verify-sample-persistence.py)
。用 [CatalogArchitectureTest](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java)
验证实际制品和依赖方向，再按[验收清单](#verification)核对运行结果。缺少报告、旧坐标残留、越层依赖、跳过关键场景均阻断验收。

<a id="minimal-crud"></a>

## 先跑通一条最小的业务路径

以 MyBatis-Plus 的 `WorkorderQueryContractTest.emptyConfigRepositoryAndPagedTechnicianAppointments` 为例。需求是“找到本租户的
`dispatch` 配置，改值，重新读取”。事务和 Mapper 已由外层提供后，业务代码只关心这些动作。

```java
ConfigQuery query = new ConfigQuery();
query.setConfigCode("dispatch");
Config config = query.firstOpt().orElseThrow(NoSuchElementException::new);
config.setConfigValue("changed");
Config updated = config.update();
```

原用例用 `first()` 后断言主键为 3，这里用 `firstOpt()` 显式处理未命中。更新仍须检查 `Objects.isNull(updated)`
，防止把并发删除当成更新成功。若业务要求唯一，改用 `findExactlyOne()` 并在数据库维护对应唯一约束。
同一条查询在测试租户 `a` 读到修改后的值，切到租户 `b` 读到 `foreign`，查已删除的 `retired` 得到空结果。

下面按依赖顺序拆开测试中的类，省略 import
和外围测试类。所有类型都在[同一份源码](../ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatisplus/repository/WorkorderQueryContractTest.java)
中，可以对照其初始化和清理代码。

```java
@Getter
@Setter
static class Config extends AggregateRoot<Long> {
    private Long id;
    private String configCode;
    private String configValue;

    @Override
    public Long id() {
        return id;
    }
}

@Getter
@Setter
static final class ConfigQuery extends Query<Config> {
    private String configCode;
}

@Getter
@Setter
@TableName("work_config")
static class ConfigRow {
    @TableId
    private Long id;
    private String configCode;
    private String configValue;
    @TableLogic
    private Integer deleted;
}

interface ConfigMapper extends BaseMapper<ConfigRow> {
}

static final class Configurations
        extends BaseRepositoryImpl<ConfigMapper, Config, ConfigRow, ConfigQuery, Long> {
}
```

`ConfigRow` 对应现成的精简测试表。标准业务表继承哪种基础实体见[实体选择表](#rows)。这里模型和行对象可以无参构造、同名属性可以直接复制，没有子项，所以
Mapper 与仓储都能留空。
[Plus 仓储父类](../ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/repository/impl/AbstractMybatisAggregateRepository.java)
已提供 `toModel`、`toPersistenceObject` 和常用 CRUD。仅列名不同时先用映射元数据，值对象转换或不可变构造才需要定制映射。

**空类仍需要装配。** 测试配置驼峰映射、租户拦截器和 `ConfigMapper`，打开租户作用域与非自动提交会话，再执行以下两行。

```java
Configurations configs = new Configurations();
configs.setBaseMapper(session.getMapper(ConfigMapper.class));
```

这个测试专门验证默认全局注册，在隔离环境回滚并注销模型和查询。常驻服务使用能按当前事务解析资源的 Mapper 代理。若 Mapper
直接来自一次手工打开的 `SqlSession`，采用[订单的局部绑定](#registry)，让仓储随会话结束。不要把上面两行放进每个请求里反复覆盖全局实例。

### 按写入意图选择方法

| 意图             | 同步业务仓储的入口                                                                     | 调用时要保留的语义                                                                                             |
|------------------|----------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------|
| 新增             | `repo.save(model)`、`saveBatch(models)`                                                | 专门用于新增，取返回模型中的生成键。唯一键冲突应让事务失败                                                     |
| 按主键读取       | `findById(id)`、`getOptById(id)`、`getById(id)`、`listByIds(ids)`                      | 前两者返回 `Optional`，`getById` 未命中返回 `null`                                                             |
| 只改已有记录     | `repo.updateById(model)`、`updateBatchById(models)`                                    | 普通实现未命中时单条返回 `null`，批量返回命中数。订单状态变更未命中会报告冲突，不能补插一单                    |
| 允许新增或更新   | `repo.saveOrUpdate(model)`、`saveOrUpdateBatch(models)`                                | 只有业务明确允许两种结果时才选择。`model.save()` 在同步 CRUD 仓储上也走此语义                                  |
| 删除             | `removeById(id)`、`removeByIds(ids)`                                                   | 需要判断是否命中时检查布尔结果。逻辑删除依赖实际实体映射或 SQL。订单取消走 `cancel()`                          |
| 直接处理持久化行 | `insertData(row)`、`findDataById(id)`、`updateDataById(id, row)`、`deleteDataById(id)` | 限仓储内部。更新用显式 `id` 定位，查询和更新返回 `Optional<P>`，删除返回受影响行数。行操作不会自动保存聚合子项 |

对照 [AggregateCrudRepository](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/AggregateCrudRepository.java)、[Plus 行级实现](../ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/repository/impl/BaseRepositoryImpl.java)
和[普通持久化规格](../docs/superpowers/specs/2026-12-12-data-business-persistence-adapters.md)。
`session.orders()` 暴露的是较窄的领域端口，调用方只使用其声明的能力。批量 API 的名称也不保证只执行一条 SQL，原子性由调用方的事务保证。

<a id="aggregate"></a>

## 从单表配置到订单聚合

继承 [AggregateRoot<ID>](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/AggregateRoot.java)
前，先回答“哪些数据缺一项就不能提交”。配置改值只涉及一行。订单一旦成交，明细必须和订单一起保存，日后目录改价也不能改变历史成交额。

| 聚合根                                                                                             | 聚合内的实体                                                                                               | 创建时负责什么                                                            | 从数据库读取时负责什么                                     |
|----------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------|------------------------------------------------------------|
| [GoodsSpu](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSpu.java)     | [GoodsSku](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSku.java)             | `listPackage` 建立套餐、可售门店和不限量规格                              | `restore` 还原商品和它的有效 SKU                           |
| [TradeOrder](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java) | [TradeOrderItem](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrderItem.java) | `place` 检查门店、非空明细和租户一致性，按分汇总，进入 `AWAITING_PAYMENT` | `restore` 保留主键、原状态、成交快照和审计值，复制明细集合 |

1. **先选身份。** 两个聚合均继承 `AggregateRoot<Long>` 并实现 `public Long id()`。`id` 是数据库主键。订单的业务查找键是
   `tenantId + orderNo`，不能仅凭单号跨租户查询。子项实现 `Entity<Long>`，由父聚合维护。
2. **把决定放在聚合内。** 创建、确认付款、取消和履约分别调用 `place`、`confirmPayment`、`cancel`、`fulfill`。订单用私有 Builder
   和不可变集合保护状态。发生转换时返回新对象并登记事件，合法重试返回原对象。调用方必须接住返回值。
3. **把依赖留在应用层。** [CatalogService.place](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)
   在事务中查 [GoodsSkuOffer](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSkuOffer.java)
   ，再由 `TradeOrderItem.fromOffer` 复制名称、单价和数量。请求提供商品规格和数量，成交价来自当前门店可售报价。订单不注入
   Mapper，不查询目录，也不负责提交。
4. **区分新建和恢复。** 仓储拿到已保存的主行和子项后调用 `restore`。如果读取已支付订单时再次调用 `place`
   ，会把历史状态重置为待支付。读取也不能再次触发下单或支付事件。

下面摘取一次下单的核心动作，假设已取得 `TradeSession session`、有效租户和订单号。完整用例逐项校验请求、按顺序生成行号、提交后再通知。

```java
GoodsSkuOffer offer = session.goods().findOffer(7L, "LUNCH-1");
TradeOrderItem item = TradeOrderItem.fromOffer(tenant, 1, offer, 2L);
TradeOrder order = TradeOrder.place(tenant, orderNo, 7L, List.of(item));
TradeOrder saved = session.orders().save(order);
```

`saved.id()` 来自数据库。单价 1250 分时，数量 2 对应 2500 分。订单支付依据保存的总额和优惠，目录以后改成 1300 分也不重算这笔订单。

<a id="query"></a>

## 业务 Query 声明什么，谁执行它

[GoodsSpuQuery](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/query/GoodsSpuQuery.java)
和 [TradeOrderQuery](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/query/TradeOrderQuery.java) 都跟随
`ddd4j-sample-domain` 发布，包名分别为 `io.ddd4j.sample.domain.goods.query` 和 `io.ddd4j.sample.domain.trade.query`
。应用和适配器都能引用它们，领域模型保持对 ORM 和宿主的独立性。

```java
@Value
@EqualsAndHashCode(callSuper = false)
public class TradeOrderQuery extends Query<TradeOrder> {
    private String tenantId;
    private String orderNo;
}
```

- **常用条件直接声明字段。** 同名、非空的业务属性默认产生等值条件。需要集合条件可用 `In`、`NotIn` 后缀，例如查询类声明
  `List<Long> shopIdIn` 对应 `shopId`。分页、排序和回填开关属于查询控制信息。租户范围由可信的事务上下文限定。
- **组合条件使用 [Query](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/Query.java) 的方法。** 优先使用模型属性引用。业务字段映射与
  PO 不同时查 `withPO(...)` 和适配器映射。不要在样例再写一套字段名转 SQL 的解析器。查询实例会累积条件，按请求新建。
- **区分取首条、严格唯一和分页。** `first()` 与 `one()` 都取首条，无结果为 `null`。`findExactlyOne()` 无结果为
  `Optional.empty()`，多于一条抛 `IllegalStateException`。`list()` 查集合，`page()` 返回记录和总数，`count()`
  只计数。需要稳定分页时明确给出可区分记录的排序键。

以下两个写法都在 `TradeSession.Transactions transactions`
的同步作用域里。第一个显式使用领域端口。第二个借助[仓储注册](#registry)直接从查询找到同一仓储。

```java
List<TradeOrder> paid = transactions.execute(tenant, session -> {
    TradeOrderQuery query = new TradeOrderQuery(tenant, null);
    query.eq(TradeOrder::getOrderState, "CONFIRMED");
    query.in(TradeOrder::getShopId, List.of(7L, 8L));
    query.orderByDesc(TradeOrder::getPlacedTime);
    query.orderByAsc(TradeOrder::getId);
    return session.orders().findList(query);
});

Optional<TradeOrder> order = transactions.execute(tenant, session ->
        new TradeOrderQuery(tenant, orderNo).findExactlyOne());
```

**组合条件不能丢掉 OR
分组。** [CatalogTradeTest.excludesRowsOutsideTheRequestedAlternatives](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java)
准备了一件编码 `P`、名称 `Lunch` 的商品。`query.ors("spuCode", "other", "spuName", "Dinner")` 应查不到，改为 `Lunch`
后才有一条。只遍历 `whereConditions` 会漏掉整组筛选。租户和未删除条件必须约束整个 OR 分组。

同一查询对象在不同层的用途也不同。普通 HTTP 读单经 `TradeOrderQueryHandler → CatalogService.order`。只有编号时走
`findByOrderNo`，附加筛选或排序时走 `listOrders → findMatching`，编号与其他条件取交集。
`QueryBus` 负责把请求交给处理器。`Query.list()` 直接查持久化仓储。CQRS 的 `ProjectedTradeOrderQuery`
则查[订单投影](#projection)，三条路径不能随意互换。

<a id="rows"></a>

## 为四张业务表选择基础实体

四张表都有 `id`、`tenant_id` 和五个审计字段。`created_by`、`created_time` 在创建后保留，`updated_by`、`updated_time` 反映最近更新，
`deleted` 为 0 才是活动记录。操作人缺省为 0，首次写入的更新时间可空。主键、租户和创建审计不能从更新请求覆盖。

| 技术         | 对照真实订单行                                                                                                                                                                                                                                                                 | 主键、租户与映射                                                                                                                                                                                                                                              |
|--------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| JPA          | [TradeOrderEntity](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/entity/TradeOrderEntity.java) 继承 `AuditEntityBase`                                                                                                                       | 显式声明 `@Id`、`GenerationType.IDENTITY` 和不可更新的 `tenant_id`。本库的 [JPA TenantAwareEntity](../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/entity/TenantAwareEntity.java) 使用 `TenantAwareId` 复合主键和雪花 ID，与现有单列自增主键不同 |
| MyBatis      | [TradeOrderPO](ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/entity/TradeOrderPO.java) 继承 `TenantAwareEntity`                                                                                                                     | PO 声明 `Long id`，`@Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")` 回填。按列显式写入，SQL 限制当前租户和活动行                                                                                                                     |
| MyBatis-Plus | [TradeOrderPO](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/entity/TradeOrderPO.java) 继承 [TenantAwareEntity](../ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/entity/TenantAwareEntity.java) | `@TableName("trade_order")`、`@TableId(type = IdType.AUTO)`。父类映射租户及 `@TableLogic`。会话工厂配置租户拦截器与 `AuditMetaObjectHandler`                                                                                                                  |
| Panache      | [TradeOrderEntity](ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/entity/TradeOrderEntity.java) 继承本框架 `TenantAwareEntity`                                                                                                       | 子类声明 `@Id` 和 `IDENTITY`，保留既有表键。CDI 提供行仓储，实体交给 Quarkus 的持久化单元管理                                                                                                                                                                 |
| R2DBC        | [TradeOrderPO](ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/entity/TradeOrderPO.java) 继承本框架 `TenantAwareEntity`                                                                                                                   | 约定从 `TradeOrderPO` 映射到 `trade_order`，由驱动返回自增键。绑定当前连接和租户，不依赖 JPA 会话                                                                                                                                                             |

五套实现各有四个行对象。商品、规格、订单、明细分别实现 [CatalogRows](ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogRows.java)
的 `GoodsSpuRow`、`GoodsSkuRow`、`TradeOrderRow`、`TradeOrderItemRow`。`copyFrom` 把业务值送入行，`restore` 负责反向转换，包括
JSON 门店列表和 `deleted` 的数值类型。不要在五套 PO 中重声明继承来的列，也不要给订单聚合添加 ORM 注解。

<a id="repositories"></a>

## 仓储接口和实现各继承谁

[GoodsSpuRepository](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/repository/GoodsSpuRepository.java)
与 [TradeOrderRepository](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/TradeOrderRepository.java)
是同步领域端口。前者知道怎样取门店报价，后者承诺按单号读取和锁定。应用服务依赖这些操作，无需知道下层使用
Mapper、EntityManager 还是 Panache。

从 [Plus 仓储接口](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/MybatisPlusTradeOrderRepository.java)
和[具体实现](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusTradeOrderRepositoryImpl.java)
看声明。下图中箭头从子类型指向它使用的父类型。

```mermaid
flowchart BT
    Impl("MybatisPlusTradeOrderRepositoryImpl") -->|extends| Base("Plus 的 BaseRepositoryImpl")
    Impl -->|implements| Contract("MybatisPlusTradeOrderRepository")
    Contract -->|extends| Port("领域端口 TradeOrderRepository")
    Contract -->|extends| Tech("Plus 的 MybatisAggregateRepository")
    Base -->|extends| Parent("AbstractMybatisAggregateRepository")
    Parent -->|implements| Tech
    Parent -->|extends| Core("Core 的 AbstractAggregateRepository")
    Tech -->|extends| Crud("AggregateCrudRepository")
    Tech -->|extends| Map("DomainObjectMapper")
    classDef business fill:#e8f4ed,stroke:#32845d,color:#123c2e
    classDef adapter fill:#eaf2ff,stroke:#4775ad,color:#153e70
    classDef common fill:#fff3df,stroke:#b57a29,color:#603b0e
    class Port,Contract,Impl business
    class Base,Parent,Tech adapter
    class Core,Crud,Map common
```

```java
public interface MybatisPlusTradeOrderRepository extends TradeOrderRepository,
        MybatisAggregateRepository<TradeOrderMapper, TradeOrder, TradeOrderPO, TradeOrderQuery, Long> {
}
```

下面摘录构造器和新增订单的方法。父类的 `insertData` 回填主键，明细引用这个主键。两个 Mapper
使用同一个会话，任一明细写入失败都由外层事务一起回滚。锁单和读回装配见完整实现。

```java
public final class MybatisPlusTradeOrderRepositoryImpl
        extends BaseRepositoryImpl<TradeOrderMapper, TradeOrder, TradeOrderPO, TradeOrderQuery, Long>
        implements MybatisPlusTradeOrderRepository {
    private final TradeOrderItemMapper details;
    private final String tenant;

    public MybatisPlusTradeOrderRepositoryImpl(
            TradeOrderMapper mapper, TradeOrderItemMapper details, String tenant) {
        super(Scope.SCOPED);
        this.details = details;
        this.tenant = tenant;
        setBaseMapper(mapper);
    }

    @Override
    public TradeOrder save(TradeOrder model) {
        if (Objects.nonNull(model.id()) || !tenant.equals(model.getTenantId())) {
            throw new IllegalArgumentException("只允许在当前租户新增聚合");
        }
        TradeOrderPO parent = insertData(toPersistenceObject(model));
        for (TradeOrderItem item : model.getItems()) {
            TradeOrderItemPO row = new TradeOrderItemPO();
            row.copyFrom(item, parent.getId());
            details.insert(row);
        }
        return findById(parent.getId()).orElseThrow();
    }
}
```

**接口与实现要绑定相同的 `M`（聚合）、`P`（持久化行）、`Q`（具体业务查询）、`ID`（主键类型）。** 两种 MyBatis 还要在最前面放主表
Mapper。明细 Mapper 是同一事务内的协作者，不占主表 Mapper 的泛型位置。选择对应技术包的类，两种 MyBatis 的接口都叫
`MybatisAggregateRepository`。

| 模块与源码                                                                                                                                                                                                                                                                                                                           | 接口继承的框架类型                                                                              | `BaseRepositoryImpl` 如何获得资源                                                                                                                                                                                                                                 |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [MyBatis](ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/MybatisTradeOrderRepository.java) · [实现](ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/impl/MybatisTradeOrderRepositoryImpl.java)                              | `MybatisAggregateRepository<TradeOrderMapper, TradeOrder, TradeOrderPO, TradeOrderQuery, Long>` | [TradeOrderMapper](ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/mapper/TradeOrderMapper.java) 继承 `MybatisCrudMapper<TradeOrderPO>`，提供真实的行 SQL，主从 Mapper 取自同一个会话                                    |
| [MyBatis-Plus](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/MybatisPlusTradeOrderRepository.java) · [实现](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusTradeOrderRepositoryImpl.java) | 同一泛型顺序，类型来自 `io.ddd4j.data.mybatisplus`                                              | [TradeOrderMapper](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/mapper/TradeOrderMapper.java) 继承 `BaseMapper<TradeOrderPO>`。常规操作用父类、Query 或 Lambda。复杂联表和锁写在 XML，禁止引入 `JdbcTemplate` |
| [JPA](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/JpaTradeOrderRepository.java) · [实现](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/impl/JpaTradeOrderRepositoryImpl.java)                                                          | `JpaAggregateRepository<TradeOrder, TradeOrderEntity, TradeOrderQuery, Long>`                   | `BaseRepositoryImpl.bind(JpaTradeOrderRepositoryImpl.class, manager, tenant)` 在当前 EntityManager 内创建仓储                                                                                                                                                     |
| [Panache](ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/repository/PanacheTradeOrderRepository.java) · [实现](ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/repository/impl/PanacheTradeOrderRepositoryImpl.java)                              | `PanacheAggregateRepository<TradeOrder, TradeOrderEntity, TradeOrderQuery, Long>`               | CDI 提供 [TradeOrderRows](ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/repository/TradeOrderRows.java)，将行仓储和租户传给 `bind`。事务由 JTA 管理                                                                    |
| [R2DBC](ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/R2dbcTradeOrderRepository.java) · [实现](ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/impl/R2dbcTradeOrderRepositoryImpl.java)                                            | `R2dbcAggregateRepository<TradeOrder, TradeOrderPO, TradeOrderQuery, Long>`                     | `bind` 接受当前响应式 Connection 和租户。`findByOrderNo`、`lockByOrderNo` 返回 `Mono<TradeOrder>`，集合查询返回 `Flux<TradeOrder>`                                                                                                                                |

新增适配时沿用 `io.ddd4j.sample.infrastructure.{技术名}` 下的 `entity/`、`repository/`、`repository/impl/` 和根包的
`XxxTradeSession`。MyBatis 两套另有 `mapper/` 及同路径的资源 XML。Panache 把 `GoodsSpuRows`、`TradeOrderRows` 放在
`repository/`。同一适配器内商品仓储和订单仓储各一对，主表和子表共四个行对象。同步接口继承领域端口，R2DBC
接口保留响应式返回类型，复用领域行为和命令。

<a id="registry"></a>

## RepositoryRegistry 如何让模型和查询找到仓储

充血入口解决“这次调用该交给哪个仓储”。 **事务仍由宿主或应用服务开启。** 先看实际调用，再看实例何时有效。

| 业务代码                       | Core 内部查找                                                                 | 最终动作                                                                            |
|--------------------------------|-------------------------------------------------------------------------------|-------------------------------------------------------------------------------------|
| `config.update()`              | `AggregateRoot.repository() → RepositoryRegistry.repository(Config.class)`    | 当前仓储的 `updateById(config)`                                                     |
| `config.save()`                | 按模型找仓储，进入 `saveAggregate`                                            | 同步 `AggregateCrudRepository` 走 `saveOrUpdate`，仅实现 `Repository` 时委托 `save` |
| `query.first()`                | `Query.one() → with() → repository() → repositoryForQuery(ConfigQuery.class)` | `findFirst(query)`，未命中返回 `null`                                               |
| `query.list()`、`query.page()` | 按运行时 Query 类型反查当前仓储                                               | `findList(query)`、`page(query)`                                                    |

[AbstractAggregateRepository](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/AbstractAggregateRepository.java)
从子类泛型解析四种类型，并实现 `registerToRegistry()`
。同步仓储的共同契约是 [AggregateCrudRepository](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/AggregateCrudRepository.java)
，模型和行之间的转换契约是 [DomainObjectMapper](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/model/DomainObjectMapper.java)
。不要在业务子类重新反射泛型、手写五次 `MappingKit.map` 或额外注册一份仓储。

### 区分类型映射和可用实例

[RepositoryRegistry](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/repository/RepositoryRegistry.java) 中的 `MODEL_NAME`
让 `"config"` 对应 `Config.class`，`MODEL_QUERY` 维护模型与具体 Query 的双向关系，`MODEL_PO`
维护模型和行类型的关系。能查到类型不代表此时存在可使用的连接。Plus 示例里，仅执行 `new Configurations()` 不足以查到仓储，
`setBaseMapper` 绑定资源后才触发注册。

| 作用域    | 何时使用                                         | 如何找到实例及退出                                                                                                                                                  |
|-----------|--------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `GLOBAL`  | 生命周期稳定、底层能按当前事务解析资源的同步仓储 | `registerToRegistry()` 调用 `RepositoryRegistry.register(...)` 登记模型和具体查询的实例索引。由宿主管理生命周期。隔离测试结束清理 `unregister` 和 `unregisterQuery` |
| `SCOPED`  | 一笔事务的会话、固定租户或一次响应式订阅         | 注册类型映射。同步仓储通过 `withRepository` 暂时可用，响应式实例通过 Reactor Context 查找                                                                           |
| `STORAGE` | Event Store、MQ Store 的专用协议                 | 只登记所需类型关系，普通业务 CRUD 受限。勿用它代替订单仓储的局部作用域                                                                                              |

一个模型只有一种具体 Query 时，默认映射可自动推断。若只做 CRUD，可以用 `Query<M>`，公共 Query 不进入业务反查索引。若多个具体
Query 共用模型，在绑定任何一个仓储前用 `RepositoryRegistry.registerDefaultQuery(TradeOrder.class, TradeOrderQuery.class)`
指定默认查询。缺省选择冲突会被拒绝，不能依赖启动顺序。

### 同步调用绑定在回调内

[CatalogDatabase.inSession](ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)
实际嵌套执行 `goods.withRepository(() -> orders.withRepository(...))`，然后才调用应用传入的函数。此时 `session.orders()`
与订单 Query 找到的仓储使用同一个会话。

```java
TradeOrder current = transactions.execute(tenant, session -> {
    TradeOrderQuery query = new TradeOrderQuery(tenant, orderNo);
    return query.firstOpt().orElseThrow(NoSuchElementException::new);
});
```

`repositoryForQuery` 先查线程内的查询绑定，再尝试查询所指向模型的线程绑定，最后才查全局查询实例。`withRepository` 在
`finally` 中恢复先前的绑定或移除本次绑定，嵌套调用、异常退出同样适用。回调外不要保存仓储引用，也不要把 `query.list()`
延迟到会话关闭后执行。没有可用实例时先检查具体泛型、绑定时机和线程边界，避免用全局注册掩盖漏装配。可对照 [RepositoryRegistryTest](../ddd4j-core/src/test/java/io/ddd4j/core/ddd/repository/RepositoryRegistryTest.java)。

### 响应式调用绑定在订阅内

[R2dbcTradeSession.execute](ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)
用同一连接绑定两套仓储，通过 `Mono.defer` 执行业务回调，再以 `contextWrite(orders::withRepository)` 和
`contextWrite(goods::withRepository)`
传递实例。订单应用直接使用回调参数。确需按查询类型反查时，在同一条链里使用 [R2dbcAggregateRepository.repositoryForQuery](../ddd4j-data/ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/repository/R2dbcAggregateRepository.java)。

```java
Mono<TradeOrder> current = reactiveTransactions.execute(tenant, (goods, orders) ->
        orders.findByOrderNo(orderNo));

Mono<TradeOrder> viaQuery = reactiveTransactions.execute(tenant, (goods, orders) ->
        R2dbcAggregateRepository.repositoryForQuery(
                TradeOrderQuery.class, R2dbcTradeOrderRepository.class)
                .flatMap(repo -> repo.findByOrderNo(orderNo)));
```

应用层持有 `ReactiveTradeSession`，使用第一种写法。第二种仅用于具体适配器内核对反向注册，不把技术接口引入应用。同步的
`query.list()`、`model.update()` 只走同步注册表。响应式查询使用 `repo.findList(query)`，响应式写入使用
`repo.updateById(model)`。不要调用 `block()`、自行 `subscribe()`
，也不要把连接存进静态字段或线程变量。[OrderR2dbcTest](../ddd4j-data/ddd4j-data-r2dbc/src/test/java/io/ddd4j/data/r2dbc/OrderR2dbcTest.java)
验证订阅内反查、嵌套覆盖与退出后的不可见性。

<a id="relations"></a>

## 关联数据何时用 fill，何时必须恢复完整聚合

**判断依据是缺少这份数据时，当前对象能否正确执行业务。** 技师不带预约仍可显示基本资料。订单没有成交明细就无法完整表达下单事实。

### 可选关联只读取这一页

[Technicians.fill](../ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatisplus/repository/WorkorderQueryContractTest.java)
演示了“需要预约才查预约”。下面的调用处于已绑定技师仓储的同步事务中。

```java
TechnicianQuery query = new TechnicianQuery();
query.setShopId(8L);
query.setCurrent(2);
query.setSize(2);
query.orderByAsc(Technician::getId);
Page<Technician> plain = query.page();
query.fills("appointment");
Page<Technician> enriched = query.page();
```

1. 数据库先按门店、租户和活动标记过滤，再分页。用例中总计 4 人，第二页是技师 4 和 6。第一次查询没有要求预约，预约读取次数为 0。
2. 第二次显式请求 `appointment`。`shouldFill()` 决定是否进入批量 `fill(query, rows)`，也可像测试那样用业务开关
   `includeAppointments` 触发。
3. 从 **本页**取预约键、去重，使用 Mapper 一次查询 `44` 和 `66`
   ，按主键索引，再按原记录顺序回填。页码、总数和排序保持不变。空结果不查关联，避免遍历每个技师单独查一次。实际业务允许空关联时也要定义缺失值的处理方式。

### 必备子项在返回领域对象前装配

订单和商品使用不可变集合。主行查询与子项读取放在同一事务内，先按父键分组，再按主行原顺序调用 `restore`。不能为方便回填给不可变模型补一组
Setter，也不能先对主从联表结果分页再猜测一页有几个订单。

| 适配器                | 从父行到子项的真实入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | 为什么这样组织                                                                                                                                       |
|-----------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|
| MyBatis、MyBatis-Plus | [原生 convert](ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/repository/impl/MybatisTradeOrderRepositoryImpl.java) · [Plus convert](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusTradeOrderRepositoryImpl.java) · [明细查询](ddd4j-sample-infrastructure-mybatisplus/src/main/resources/io/ddd4j/sample/infrastructure/mybatisplus/mapper/TradeOrderItemMapper.xml) | 一次收集主键，`details.children(ids)` 用 `IN` 取子行，按 `orderId` 分组、`line_no` 排序。列表转换不能对每行再调一次查库的 `toModel`                  |
| JPA、Panache          | [JPA 集合映射](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/entity/TradeOrderEntity.java) · [Panache 集合映射](ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/entity/TradeOrderEntity.java)                                                                                                                                                                                                                     | `@OneToMany` 与 `FetchMode.SUBSELECT` 加载同批父行的子项，过滤已删除明细，按 `lineNo` 排序。在持久化上下文关闭前完成转换                             |
| R2DBC                 | [withDetails](ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/repository/impl/R2dbcTradeOrderRepositoryImpl.java)                                                                                                                                                                                                                                                                                                                                        | 先消费当前主结果集，按最多 256 个父键一批，用 `concatMap` 顺序查明细，`collectMultimap` 分组后重建。大列表优先分页，非阻塞并不消除收集结果的内存成本 |

要排查 N+1，比较一页 1 个和 20 个父对象的明细查询次数，另计分页的总数查询。目标是随批次增加，不能把“固定两条
SQL”当作所有驱动都已验证的保证。

<a id="transactions"></a>

## 把报价、写入、租户和通知放在正确的事务中

[TradeSession.Transactions](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/TradeSession.java)
向同步应用暴露 `execute(tenant, work)`。一次调用中，`session.goods()` 和 `session.orders()` 必须看到同一租户、共用同一事务。创建商品时主行已写而
SKU 重复，整笔回滚。下单时先查报价，再保存主行、回填生成键、写明细，最后重读主键和审计值。

| 业务动作             | 要保护的事实                                                                                                                                                    | 从哪里核对                                                                                                                                                                                                                                                                                         |
|----------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 读取可售报价         | 同一租户下关联商品和 SKU，均未删除，商品上架、库存模式为 `UNLIMITED`，有价格且适用于当前门店。持共享锁到下单完成                                                | [Plus 报价 SQL](ddd4j-sample-infrastructure-mybatisplus/src/main/resources/io/ddd4j/sample/infrastructure/mybatisplus/mapper/GoodsSpuMapper.xml) · [JPA 报价查询](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/impl/JpaGoodsSpuRepositoryImpl.java) |
| 写入父子行           | `tenant_id + spu_code`、`tenant_id + sku_code`、`tenant_id + order_no` 各自在租户内唯一。复合外键还约束子项所属租户。MySQL 重复键 1062 转为 `DuplicateTradeKey` | [四表约束](ddd4j-sample-infrastructure-common/src/main/resources/db/catalog-trade/V1_0_0__catalog_trade.sql) · [同步异常转换](ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogDatabase.java)                                                                |
| 确认付款、取消、履约 | 按租户和单号锁住未删除订单，再做状态转换。只更新状态、实付、支付时间和更新审计，保留创建审计、成交价与明细。未命中不能当作新增                                  | [锁单与局部更新](ddd4j-sample-infrastructure-mybatisplus/src/main/resources/io/ddd4j/sample/infrastructure/mybatisplus/mapper/TradeOrderMapper.xml) · [聚合转换](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java)                                             |
| 事件通知             | 下单在写事务成功后发布 `TradeOrderPlaced`。付款、取消和履约先从变更对象取走待发事件，提交成功后发布。回滚不发布                                                 | [同步事务编排](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) · [响应式事务编排](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/ReactiveCatalogService.java)                                                                                                          |

### 租户隔离与资源归属

同步入口通过 `CatalogDatabase.execute` 打开 `ThreadContext.Scope` 并设置 `TENANT_ID`，结束时恢复外层上下文。原生 MyBatis
的手写 SQL 从作用域取租户或绑定事务传入的租户，Plus 配置租户拦截器，专用锁单 SQL 也带租户条件。JPA、Panache 和 R2DBC
绑定租户后，专用查询仍须检查主从行的可见范围。不要从请求正文覆盖路由已经确定的租户，`ignoreTenantId()` 也不能扩大本次交易的可见范围。

**同步业务回调先返回，仓储适配器再提交，最后 `transactions.execute(...)` 才把结果交给应用。**
若接入方改为加入已有外层事务，业务函数返回时外层仍可能回滚，需要把通知挂到真正的提交完成回调上。

| 使用方                                      | 持久化实现和所有者                                                                                                                                       | 提交、回滚及释放                                                                                                                                                                                         |
|---------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Micronaut、Dropwizard                       | [MybatisTradeSession](ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)                 | 每次调用打开 `openSession(false)`，两套 Mapper 共用会话。成功才提交，异常关闭未提交会话                                                                                                                  |
| Guice / Javalin                             | [MybatisPlusTradeSession](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java) | 由样例工厂配置四个 Mapper、租户拦截器和审计填充。一次交易一个会话。不要误认成由 Guice 自动提交                                                                                                           |
| Spring MVC、Spring 三个专项入口、Helidon MP | [JpaTradeSession](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/JpaTradeSession.java)                                 | 宿主实例持有工厂，每次新建 EntityManager，`JpaAggregateRepository.executeIndependent` 界定资源本地事务。宿主销毁时关闭工厂                                                                               |
| Quarkus                                     | [PanacheTradeSession](ddd4j-sample-infrastructure-panache/src/main/java/io/ddd4j/sample/infrastructure/panache/PanacheTradeSession.java)                 | 从 CDI 取得 `GoodsSpuRows` 和 `TradeOrderRows`，由 `PanacheTransactions.requiringNew` 开启独立 JTA 事务。初始化四表的库必须和 ORM 数据源相同                                                             |
| Vert.x                                      | [R2dbcTradeSession](ddd4j-sample-infrastructure-r2dbc/src/main/java/io/ddd4j/sample/infrastructure/r2dbc/R2dbcTradeSession.java)                         | 首次订阅时独立初始化表结构。每次业务订阅由 [R2dbcTransactions](../ddd4j-data/ddd4j-data-r2dbc/src/main/java/io/ddd4j/data/r2dbc/transaction/R2dbcTransactions.java) 获取连接、实际提交或回滚，并释放连接 |

### 响应式路径的成功和失败

```mermaid
flowchart TD
    HTTP("Vert.x") --> API("ReactiveCatalogApi")
    API --> APP("ReactiveCatalogService 复用命令校验与领域规则")
    APP --> TX("订阅时由 R2dbcTransactions 获取连接")
    TX --> DB("绑定租户和两套仓储，串行读写父子行")
    DB -->|写入成功| Commit("提交并释放连接")
    DB -->|事务中出错或取消订阅| Rollback("回滚并释放连接")
    Commit -->|首次状态变更| Event("发布待发事件")
    Commit -->|原键同额重试| Reply("返回首次支付快照")
    Event -->|发布成功| Reply
    Event -->|发布失败| Error("返回失败，已提交状态保留")
    classDef host fill:#eaf2ff,stroke:#4775ad,color:#153e70
    classDef done fill:#e8f4ed,stroke:#32845d,color:#123c2e
    classDef failed fill:#fff3df,stroke:#b57a29,color:#603b0e
    class HTTP,API,APP,TX,DB host
    class Commit,Event,Reply done
    class Rollback,Error failed
```

[ReactiveCatalogApi](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/ReactiveCatalogApi.java)
让命令执行器返回发布者，`ReactiveCatalogService` 共用 `CatalogService.goodsFor`、`validateOrder`、`validateItem`、`payment`、
`transition` 和领域模型。报价和子项按顺序处理，返回发布者时尚未提交。Vert.x 通过 `Future.fromCompletionStage`
衔接异步结果，认证工作线程只处理宿主所需的作用域。 **客户端断连和取消事务订阅要分开验证。** Vert.x 会等待已经接纳的操作完成。若在
R2DBC 写事务内部主动取消订阅，则必须回滚已写入的父子行。

<a id="hosts"></a>

## 如何让同一套订单接入不同宿主

[样例聚合 POM](pom.xml) 管理 40 个子模块，包含 7 个跨业务共享模块、5 个持久化实现和 28
个宿主。选择顺序是先定同步或响应式，再确定谁拥有会话和提交权，最后选择对应仓储。

### 七个共享模块和五个持久化实现如何协作

| 模块                                 | 为什么单独存在                                                                                                                                                                                                                                                                                                                                   | 从哪里追调用                                                                                                                                                                                                                                                                                                                              |
|--------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `ddd4j-sample-domain`                | `GoodsSpu` 和 `TradeOrder` 各自管理规格和订单明细。下单从目录报价复制成交名称、单价和数量，聚合汇总金额并进入 `AWAITING_PAYMENT`。以后目录改价，支付仍基于订单里的成交快照。两个仓储使用的类型化查询和聚合一起发布。领域还定义仓储端口、`TradeSession`、状态冲突和领域事件。                                                                     | [成交明细](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrderItem.java) · [订单聚合](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/model/TradeOrder.java) · [事务端口](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/trade/repository/TradeSession.java)                         |
| `ddd4j-sample-client`                | 提供命令、分页输入和响应视图，不依赖领域聚合和存储。路径字段由入口绑定。                                                                                                                                                                                                                                                                         | [命令契约](ddd4j-sample-client/AGENTS.md)                                                                                                                                                                                                                                                                                                 |
| `ddd4j-sample-app`                   | `CatalogCommands` 和查询处理器将输入交给 `CatalogService`。服务决定哪些仓储操作必须在一次租户事务内完成，聚合决定状态能否转换。同步和响应式的应用服务、命令执行器和投影视图都在这里。                                                                                                                                                            | [命令执行器](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java) · [应用服务](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)                                                                                                                                                       |
| `ddd4j-sample-adapter-http`          | `CatalogEndpoints` 定义跨宿主端点。普通及鉴权 MVC 直接调用应用服务，返回类型化视图。`CatalogApi` 解析输入、分派命令和查询、构造 `Reply`。`CatalogCqrs` 复用同一套写用例，另接宿主写总线和订单投影。JAX-RS 宿主还能复用 `CatalogResource` 和 `CatalogCqrsResource` 的 HTTP 方法。                                                                 | [端点契约](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogEndpoints.java) · [普通入口](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogApi.java) · [CQRS 入口](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java) |
| `ddd4j-sample-infrastructure-common` | 固定 DDL 与公共行转换只维护一份。同步入口从类路径发现一个事务实现。                                                                                                                                                                                                                                                                              | [共享边界](ddd4j-sample-infrastructure-common/AGENTS.md) · [行映射](ddd4j-sample-infrastructure-common/src/main/java/io/ddd4j/sample/infrastructure/CatalogRows.java)                                                                                                                                                                     |
| `ddd4j-sample-bootstrap`             | `CatalogRuntime.start` 接受连接配置或 `DataSource`，组装 `CatalogDatabase → CatalogService → CatalogApi`，把时钟和事件发布器交给服务。默认发布器通过领域事件的 `publish()` 转给框架，也可由宿主显式传入。支付路由接管 Web 幂等的 SPI 声明放在此处。                                                                                              | [组装入口](ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java) · [支付策略注册](ddd4j-sample-adapter-http/src/main/resources/META-INF/services/io.ddd4j.web.core.idempotency.ApplicationIdempotencyPolicy)                                                                                                |
| `ddd4j-sample-testkit`               | 提供样例间共用的 HTTP 测试传输及认证驱动契约。各宿主提供 `AuthSampleDriver`，共享断言观察登录、权限拒绝、异常、登出和主体清理。`CatalogPersistenceAssertions` 由四种同步适配器各自的测试入口调用，响应式取消由 bootstrap 的 [R2dbcCatalogTest](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java) 使用 R2DBC 实现验证。 | [共享持久化断言](ddd4j-sample-testkit/src/main/java/io/ddd4j/sample/testkit/CatalogPersistenceAssertions.java) · [认证断言](ddd4j-sample-testkit/src/main/java/io/ddd4j/sample/testkit/SampleContractAssertions.java) · [交易回归源码](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java)                        |

`ddd4j-sample-infrastructure-common` 维护四表初始脚本和[支付凭据增量脚本](README.md#payment-receipt)
。五个基础数据模块的测试使用初始表定义，样例支付还要求三列凭据。四套同步实现复用其事务引导，R2DBC 只复用表定义和行转换，业务
SQL 交给响应式驱动。仅在 `test` 作用域发现一个依赖，无法证明宿主生产入口使用了它。

### 从宿主 POM 到实际连接

1. **同步接入。** 以 [Javalin POM](ddd4j-sample-javalin/pom.xml) 为例，选择 `ddd4j-sample-bootstrap` 和一个同步实现。
   `CatalogRuntime.start → CatalogDatabase.open` 使用 `ServiceLoader` 查找 [CatalogDatabase$Adapter 注册文件](ddd4j-sample-infrastructure-mybatisplus/src/main/resources/META-INF/services/io.ddd4j.sample.infrastructure.CatalogDatabase$Adapter)。同步提供者为零或多于一个都会报错。初始化共享表后才创建事务入口。以前只依赖 `ddd4j-sample-bootstrap`
   的调用者也需要选择一个同步实现。
2. **响应式接入。** 以 [Vert.x POM](ddd4j-sample-vertx/pom.xml) 为例，选择 `ddd4j-sample-infrastructure-r2dbc`，由宿主调用
   `ReactiveCatalogRuntime.start(R2dbcTradeSession.open())`，投影模式再调用 `cqrs`。它不注册同步 SPI。`CATALOG_R2DBC_URL`
   可传驱动选项，沿用 `CATALOG_JDBC_URL` 时只提取 MySQL 地址和库名，JDBC 专用参数不转发。
3. **Spring 使用同步 JPA。** [普通 MVC](ddd4j-sample-spring/pom.xml) 与三个变体都直接返回 HTTP 响应。普通模块中用于响应式互读的依赖限定为
   `test`，不能随 WAR 部署。
4. **替换实现时一起检查装配。** 同步提供者只能选一个，更换时同步检查驱动、实体发现或 Mapper 注册、租户、审计、事务和关闭回调。Quarkus
   还需核对 [ORM 扫描与数据源](ddd4j-sample-quarkus/src/main/resources/application.properties)。跨越同步与响应式边界时连同应用编排、HTTP
   返回值和取消语义一起调整。映射表、依赖、测试及 [CI 预期](../scripts/verify-sample-persistence.py) 要成套变更。

各实现的细节分别维护在 [JPA](ddd4j-sample-infrastructure-jpa/AGENTS.md)、[MyBatis](ddd4j-sample-infrastructure-mybatis/AGENTS.md)、[MyBatis-Plus](ddd4j-sample-infrastructure-mybatisplus/AGENTS.md)、[Panache](ddd4j-sample-infrastructure-panache/AGENTS.md)
和 [R2DBC](ddd4j-sample-infrastructure-r2dbc/AGENTS.md)
子指南。启动命令见[选型与运行说明](README.md#在-20x-选择持久化实现)。

## 同一个宿主为什么有四组样例

下表按同步入口说明。Vert.x 四组样例走响应式入口，复用相同的 HTTP 业务契约。

| 样例组                         | 它要说明的事情                                                                                                                                       | 写入后从哪里读订单                                                                                                             |
|--------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------|
| 普通交易 `ddd4j-sample-<宿主>` | HTTP 前缀为 `/api`。Spring MVC 直接接收命令对象，其他同步入口通过 `CatalogApi` 分派命令和查询，Vert.x 使用 `ReactiveCatalogApi`。                    | 同步用例进入 `CatalogService.order`，响应式用例进入 `ReactiveCatalogService`。均按租户读取已提交订单与成交明细。               |
| `-cqrs`                        | 在 `/orders/catalog` 复用同一个 `CatalogCommands`，向 `CatalogCqrs` 传入该宿主装配的写总线。它还创建只装有 `CatalogOrderView` 的 `DefaultQueryBus`。 | 商品查询仍走 `CatalogApi.goods`。订单查询只取已投影的快照，调用 `POST /orders/catalog/projections/orders/{orderNo}` 才会刷新。 |
| `-satoken`                     | 在 `/orders/catalog` 前接入宿主自己的 Sa-Token 登录、会话绑定、路由鉴权和清理。通过检查后调用共享商品交易入口。                                      | 使用普通交易查询。令牌和权限数据由原生安全组件维护。                                                                           |
| `-shiro`                       | 用同一套交易检验 Shiro Realm、Subject、会话和权限检查在该宿主如何工作。写操作放行后进入同一份订单代码。                                              | 使用普通交易查询。宿主负责请求结束后的 Subject 解绑。                                                                          |

七种 Runtime 各有普通、CQRS、Sa-Token、Shiro 四个宿主，共 28 个。部署方式和运行命令见[样例运行说明](README.md)。

<a id="spring-hosts"></a>

## Spring 如何选择入口

四个模块同级，每个模块都是完整的 Spring MVC WAR，可直接交给外部 Servlet 6 容器。先读普通入口，再按需要看一个变体。不要把任一
WAR 作为另一个模块的依赖，也不要给普通版增加模式开关或独立的启动支持模块。

两个鉴权 WAR 通过 XML
各自调用 [RbacConfig.springAccounts](ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/rbac/RbacConfig.java)。
`alice` 通过读者角色只读，`writer` 拥有读写权限。Sa-Token 将读写权限直接授给 `writer`，Shiro 通过同名角色授予。撤销 Shiro
写入者角色会收回其权限，不影响另一个应用中的直接授权。普通和 CQRS 容器都不创建账户服务。

| 目标                   | 选用的 WAR                                              | 重点读哪处                                                                                                                                                                                                                                            |
|------------------------|---------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 无鉴权下单、支付和查单 | [spring](ddd4j-sample-spring/README.md)                 | [MVC 配置](ddd4j-sample-spring/src/main/webapp/WEB-INF/spring-mvc.xml) 扫描本地 Controller 及共用的 MVC 适配器，绑定请求上下文、幂等与操作记录                                                                                                        |
| 令牌鉴权               | [spring-satoken](ddd4j-sample-spring-satoken/README.md) | [根容器](ddd4j-sample-spring-satoken/src/main/webapp/WEB-INF/applicationContext.xml) 管理权限源和 `saTokenFilter`，过滤器在请求结束时清理线程上下文                                                                                                   |
| 会话鉴权               | [spring-shiro](ddd4j-sample-spring-shiro/README.md)     | [根容器](ddd4j-sample-spring-shiro/src/main/webapp/WEB-INF/applicationContext.xml) 注册 Realm、安全管理器和 `shiroFilter`，[TradeRealm](ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/auth/TradeRealm.java) 从共享账户读取角色和权限 |
| 命令与查询分离         | [spring-cqrs](ddd4j-sample-spring-cqrs/README.md)       | [根容器](ddd4j-sample-spring-cqrs/src/main/webapp/WEB-INF/applicationContext.xml) 暴露 `catalogApi.executor()`，`SpringCommandBus` 发现执行器，查询依赖独立快照                                                                                       |

```mermaid
flowchart LR
    W["Servlet 容器读取 web.xml"] --> L["ContextLoaderListener"]
    L --> R["applicationContext.xml 根容器"]
    R --> C["CatalogService 与 JPA 事务"]
    W --> D["DispatcherServlet"]
    D --> M["spring-mvc.xml 子容器"]
    M --> A["请求拦截器与控制器"]
    A -->|"注入父容器中的交易入口"| C
    A -->|"鉴权失败"| E["401 或 403，清理上下文"]
```

从 [web.xml](ddd4j-sample-spring/src/main/webapp/WEB-INF/web.xml)
开始看生命周期。根容器导入 [spring-trade.xml](ddd4j-sample-bootstrap/src/main/resources/ddd4j-sample/spring-trade.xml)
，用事务工厂、`SpringDomainEventPublisher` 和时钟构造唯一的 `CatalogService`。卸载时关闭服务及本应用的缓存。仅 CQRS 通过
`CatalogRuntime.fromService` 复用同一服务装配命令与投影。子容器扫描本地 `adapter.web` 和共享的 `adapter.http.spring`
。容器负责监听地址、端口与上下文路径。控制器保持注解映射，禁止在控制器或测试启动代码里另建一套订单服务。

两个鉴权应用由 `DelegatingFilterProxy` 从根容器取得本应用的过滤器，再由子容器的 `OrderAccessInterceptor`
检查路径与权限。匹配使用应用内路径，部署到非根路径时也须保护 `/api/**`、`/orders/**`、`/auth/me` 与 `/auth/logout`
。普通入口不加载鉴权引擎，访问 `/auth/me` 返回 404。四个应用均保留租户边界与支付幂等键。

### 沿真实的调价请求理解四表 CRUD

四个 WAR 的商品维护和订单分页入口均为 `/api`
。原有七个交易接口仍按上表选择前缀。其他宿主将九个新增操作放在自己的交易前缀下。先看[可直接执行的调价示例](ddd4j-sample-spring/README.md#用同一规格验证新旧订单)
，再按下面的顺序追踪。

1. [CatalogManagementController.prices](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/spring/CatalogManagementController.java)
   接收 `PUT /api/goods/LUNCH/skus/prices`。租户来自请求头，商品编码来自路径，正文只提交规格编码与新售价。鉴权版先由原生登录后端确认主体，
   `TradeAccessInterceptor` 再校验唯一租户头、成员关系及 `@TradePermission`。仅信任成员记录中的操作人 ID。
2. [CatalogService.changePrices](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java) 在 `modify`
   中按租户和编码锁定商品。[GoodsSpu.changePrices](ddd4j-sample-domain/src/main/java/io/ddd4j/sample/domain/goods/model/GoodsSpu.java)
   校验整批规格，返回保留原有标识的新聚合。若一个编码不属于该商品，整批失败。不同商品的编码不能拼成同一次更新。
3. [JpaGoodsSpuRepository](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/JpaGoodsSpuRepository.java)
   将领域端口和框架仓储组合起来。[实现类](ddd4j-sample-infrastructure-jpa/src/main/java/io/ddd4j/sample/infrastructure/jpa/repository/impl/JpaGoodsSpuRepositoryImpl.java)
   继承 `BaseRepositoryImpl<GoodsSpu, GoodsSpuEntity, GoodsSpuQuery, Long>`，复用通用读写，在 `replace` 处理主行及规格差异。
   `GoodsSkuEntity` 归商品管理，`TradeOrderItemEntity` 归订单管理。两个子表都不能由 HTTP 绕过聚合单独改写。
4. 事务成功返回后，适配器清除该租户、该编码的商品详情，再以 `R.success(GoodsSpuVO)` 返回。查询订单直接读取成交行，不会根据最新
   SKU 重新计算。买两件时单价从 1250 改为 1600，原单应保持 2500，新单应为
   3200。见 [SpringOrderHttpTest](ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java)。
5. `CatalogPageQuery` 只携带页码、大小和筛选值。同步服务将其转为 `GoodsSpuQuery` 或 `TradeOrderQuery`，在事务作用域中调用
   `page()`。批量按编码读取用 `in` 和 `list()`。分页以父记录为单位，再装配子项。响应式路径复用筛选规则，用订阅中的连接和响应式仓储完成查询，禁止阻塞取值。

### 每个框架能力如何观察

| 能力               | 观察入口与边界                                                                                                                                                                                                                                                               |
|--------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Core、Data、Kit    | [两个聚合及其端口](ddd4j-sample-domain/AGENTS.md) 使用类型化 Query，注册表只在当前事务生效。应用服务用 `StrKit` 判断可选筛选条件和必填文本。五套适配器共用聚合规则，保留各自的关系映射与锁。                                                                                 |
| Runtime、Auth、Web | XML 注册 `SpringDomainEventPublisher`。普通版无需登录。鉴权版从真实令牌或会话建立主体，未登录 401，越权或选择未授权租户 403，已授权租户内目标不存在 404。失败和登出也要清理上下文。                                                                                          |
| Annotation         | [TradeOperationInterceptor](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/spring/TradeOperationInterceptor.java) 在请求完成时读取 `@ApiModule` 和 `@ApiOperationLog`，记录状态和可信操作人，发布本地操作通知。它与业务提交后的领域事件分开。          |
| Cache              | [CatalogCache](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/spring/CatalogCache.java) 隔离应用和租户。普通及鉴权入口缓存商品详情 60 秒。租约缓存单独命名。支付原键同金额重试由行锁与订单状态判定。跨实例写入需要共享失效机制，本地缓存只演示单实例。 |
| Metrics            | [Spring CQRS](ddd4j-sample-spring-cqrs/README.md) 用投影运行器和 OpenTelemetry 观察成功、失败、重试与检查点。订单详情按租户和订单号读快照，后台分页读已提交的业务表。重启后显式重建，进程内检查点无法代替持久事件历史。                                                      |

### 宿主与共享层的目录约束

- 公共 `ddd4j-sample-adapter-http` 按端点、响应、幂等和原生 HTTP 协议分包。请求转换、状态映射和支付路径匹配放在这里。独立于
  Spring、Micronaut、Quarkus 等宿主的启动方式。
- 公共 `ddd4j-sample-bootstrap` 按传入的事务和发布器装配用例、命令总线、查询总线与投影。这里不能写死数据库实现或引入某一个运行框架的
  Controller。
- 宿主将订单入口放在 `adapter.web.controller`、`adapter.web.resource` 或 `adapter.web.route`，按需增加
  `adapter.web.advice`。这些类从宿主接收已装配的入口，不读取数据源配置，不创建服务和总线。原生鉴权组件只在需要它的宿主中注册。
- Spring 的入口和装配文件放在 `src/main/webapp/WEB-INF/`，原生鉴权组件按需放在 `adapter.web.auth`。其他框架保留原生启动类、CDI
  或 Bundle 发现入口，工厂、生产方法和框架命令执行器分别放在 `start.config`、`start.command`。已有启动类可以直接编排生命周期，无需空包或透传类。

<a id="runtime-entries"></a>

## 七种 runtime 如何接上订单

每行四个链接按普通、CQRS、Sa-Token、Shiro 的顺序排列。先看左侧宿主选择，再看路由把请求交给哪个入口。

| Runtime 与持久化               | 原生入口和总线的归属                                                                                                                                                                                    | 各变体源码入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
|--------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Spring · JPA                   | [普通 MVC](ddd4j-sample-spring/AGENTS.md) 在 Servlet 请求线程访问 JPA。[CQRS](ddd4j-sample-spring-cqrs/AGENTS.md) 由 Spring 绑定执行器和投影。                                                          | [Sa-Token](ddd4j-sample-spring-satoken/AGENTS.md) · [Shiro](ddd4j-sample-spring-shiro/AGENTS.md)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| Guice / Javalin · MyBatis-Plus | 普通入口在 `Javalin.create` 中安装 Web 适配器并显式注册路由。CQRS 的 `startCatalog` 把共享执行器交给 `JavalinCommandBus.create`，并用 Guice 的领域事件发布器接收交易事件。                              | [普通](ddd4j-sample-javalin/src/main/java/io/ddd4j/sample/javalin/JavalinSample.java) · [CQRS](ddd4j-sample-javalin-cqrs/src/main/java/io/ddd4j/sample/javalin/cqrs/JavalinCqrsApplication.java) · [Sa-Token](ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/NativeAuthLifecycle.java) · [Shiro](ddd4j-sample-javalin-shiro/src/main/java/io/ddd4j/sample/javalin/shiro/NativeAuthLifecycle.java)                                                                                                                                                                                                                                                                  |
| Quarkus · Panache              | CDI 生产方法装配 `CatalogApi` 或 `CatalogCqrs`。资源直接注入入口，继承共享 JAX-RS 路由。                                                                                                                | [普通](ddd4j-sample-quarkus/src/main/java/io/ddd4j/sample/quarkus/adapter/web/resource/CatalogTradeResource.java) · [CQRS](ddd4j-sample-quarkus-cqrs/src/main/java/io/ddd4j/sample/quarkus/cqrs/adapter/web/resource/CatalogTradeResource.java) · [Sa-Token](ddd4j-sample-quarkus-satoken/src/main/java/io/ddd4j/sample/quarkus/satoken/config/SaTokenRequestFilter.java) · [Shiro](ddd4j-sample-quarkus-shiro/src/main/java/io/ddd4j/sample/quarkus/shiro/config/ShiroRequestFilter.java)                                                                                                                                                                                                     |
| Micronaut · MyBatis            | 普通 `@Controller` 用 `@ExecuteOn(BLOCKING)` 执行同步交易，工厂将配置和发布器装配为 `CatalogApi`。CQRS 控制器只注入 `CatalogCqrs`。                                                                     | [普通](ddd4j-sample-micronaut/src/main/java/io/ddd4j/sample/micronaut/adapter/web/controller/CatalogTradeController.java) · [CQRS](ddd4j-sample-micronaut-cqrs/src/main/java/io/ddd4j/sample/micronaut/cqrs/adapter/web/controller/CatalogTradeController.java) · [Sa-Token](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-satoken/src/main/java/io/ddd4j/sample/micronaut/satoken/NativeAuthFilter.java) · [Shiro](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-samples/ddd4j-sample-micronaut-shiro/src/main/java/io/ddd4j/sample/micronaut/shiro/NativeAuthFilter.java) |
| Vert.x · R2DBC                 | 普通应用启动 runtime 后装配 `Router`，通过 `Future.fromCompletionStage` 接收 R2DBC 的异步结果。CQRS 应用显式创建 `VertxCommandBus` 和 `VertxDomainEventPublisher`，注册写路由与投影路由。               | [普通](ddd4j-sample-vertx/src/main/java/io/ddd4j/sample/vertx/adapter/web/route/VertxOrderRoutes.java) · [CQRS](ddd4j-sample-vertx-cqrs/src/main/java/io/ddd4j/sample/vertx/cqrs/VertxCqrsApplication.java) · [Sa-Token](ddd4j-sample-vertx-satoken/src/main/java/io/ddd4j/sample/vertx/satoken/VertxSaTokenApplication.java) · [Shiro](ddd4j-sample-vertx-shiro/src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java)                                                                                                                                                                                                                                                         |
| Helidon MP · JPA               | 普通 MP 应用把已组装的 `CatalogTradeResource` 作为 JAX-RS singleton 交给服务器。`HelidonCqrsJaxRsApplication` 用共享执行器构造 `DefaultCommandBus` 再创建 `CatalogCqrs`。                               | [普通](ddd4j-sample-helidon/src/main/java/io/ddd4j/sample/helidon/HelidonOrderApplication.java) · [CQRS](ddd4j-sample-helidon-cqrs/src/main/java/io/ddd4j/sample/helidon/cqrs/adapter/web/resource/CatalogTradeResource.java) · [Sa-Token](ddd4j-sample-helidon-satoken/src/main/java/io/ddd4j/sample/helidon/satoken/NativeAuthFilter.java) · [Shiro](ddd4j-sample-helidon-shiro/src/main/java/io/ddd4j/sample/helidon/shiro/NativeAuthFilter.java)                                                                                                                                                                                                                                           |
| Dropwizard · MyBatis           | 普通 `Application` 分别安装 runtime 和 Web Bundle，在 `run` 中向 Jersey 注册持有 `CatalogApi` 的资源。`DropwizardCqrsApplication` 用 `DropwizardCommandBus.create(application, executors)` 创建写总线。 | [普通](ddd4j-sample-dropwizard/src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderApplication.java) · [CQRS](ddd4j-sample-dropwizard-cqrs/src/main/java/io/ddd4j/sample/dropwizard/cqrs/adapter/web/resource/CatalogTradeResource.java) · [Sa-Token](ddd4j-sample-dropwizard-satoken/src/main/java/io/ddd4j/sample/dropwizard/satoken/NativeRequestFilter.java) · [Shiro](ddd4j-sample-dropwizard-shiro/src/main/java/io/ddd4j/sample/dropwizard/shiro/NativeRequestFilter.java)                                                                                                                                                                                                          |

认证变体共用交易规则，但权限字符串由宿主选择。比如 Javalin Sa-Token 在已匹配的支付路由检查 `order:pay`，Vert.x Shiro 在
worker 上绑定原生 Subject，为支付检查 `order:write`。遇到 401 或 403，先看对应过滤器、路由和当前主体。通过鉴权后，金额不符的
409
才由订单聚合决定。[Javalin Sa-Token 路由鉴权](ddd4j-sample-javalin-satoken/src/main/java/io/ddd4j/sample/javalin/satoken/JavalinSaTokenApplication.java) · [Vert.x Shiro 请求作用域](ddd4j-sample-vertx-shiro/src/main/java/io/ddd4j/sample/vertx/shiro/VertxShiroApplication.java)

<a id="payment"></a>

## 一笔支付确认，从 Javalin 的 HTTP 路由到 MySQL 提交

以普通样例 `JavalinSample.main → startBasic` 为例。它用 `CatalogRuntime.start()` 创建 `CatalogApi`，注册 Guice 的事件发布器，安装
`Ddd4jJavalinWeb`，再通过 `CatalogTradeRoutes.register(catalog)` 暴露端点。这个启动入口关闭 Bearer 认证，没有安装通用 HTTP
幂等租约。跟踪 `POST /api/orders/{orderNo}/payment`
时，可以直接看到订单业务如何处理重试。[启动与 SPI 注册](ddd4j-sample-javalin/src/main/java/io/ddd4j/sample/javalin/JavalinSample.java) · [支付路由](ddd4j-sample-javalin/src/main/java/io/ddd4j/sample/javalin/adapter/web/route/CatalogTradeRoutes.java)

```mermaid
sequenceDiagram
    participant H as Javalin 路由
    participant A as CatalogEndpoints / CatalogApi
    participant C as DefaultCommandBus / CatalogCommands
    participant S as CatalogService
    participant D as MybatisPlusTradeSession / MyBatis-Plus
    participant O as TradeOrder
    participant E as DomainEventPublisher
    H->>A: confirmPayment(幂等键, 租户, 订单号, 正文)
    A->>C: execute(ConfirmTradePaymentCmd)
    C->>S: confirmPayment(command)
    S->>D: execute(tenant) 并按订单号加行锁
    D-->>S: 已锁定的订单及明细
    S->>O: confirmPayment(金额, 时间, 幂等键)
    alt 首次有效确认
        O-->>S: 新订单状态及支付确认事件
        S->>D: updateById 并重读订单
        D-->>S: 提交成功，事务返回
        S->>E: publish(TradeOrderPaymentConfirmed)
    else 已确认且原键和金额都相同
        O-->>S: 原订单
        S->>D: 结束事务，无更新及新事件
        S->>O: paymentSnapshot() 重建首次确认结果
    else 状态、请求键或金额冲突
        O-->>S: TradeOrderStateConflict
        S->>D: 异常退出，关闭未提交会话
    end
    A-->>H: Reply 的 HTTP 状态和 JSON
```

1. **宿主取参数，适配层校验 HTTP 契约。** 在 Javalin，路由把 `Idempotency-Key`、租户、订单号和正文交给
   `CatalogEndpoints.confirmPayment`。四参入口拒绝空白键，再由 `submitPayment` 将原键与整数分值交给命令总线。Spring MVC
   直接构造同一份 `ConfirmTradePaymentCmd`。
2. **命令选执行器，应用服务开事务。** `DefaultCommandBus.execute` 按命令的具体类型查找执行器。
   `CatalogCommands.supportedCommands` 包含该支付命令，`execute` 将其交给 `CatalogService.confirmPayment`
   。服务校验租户、订单号和非负金额，然后调用 `change → transactions.execute(tenant, …)`
   。业务代码由此决定锁定、校验、写入必须是同一笔工作。[命令分派](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/command/DefaultCommandBus.java) · [执行器](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/executor/CatalogCommands.java) · [事务用例](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/CatalogService.java)
3. **仓储先锁当前租户的订单，聚合才判断能否支付。** `orders.lockByOrderNo`
   按租户、单号和活动行定位。聚合校验成交金额和原键摘要。首次确认写订单状态、实付、支付时间与三项凭据。同一请求重试返回原对象，跳过持久化和事件。
4. **数据库先提交，应用再发领域事件。** 状态改变时 `orders.updateById` 更新一行并重读持久化结果，应用从变更后的聚合取出待发事件。事务回调成功后
   `MybatisPlusTradeSession` 才执行 `session.commit()`。发生异常则关闭未提交会话。`transactions.execute` 返回后，
   `CatalogService` 才调用 `publisher.publish`。所以发布阶段失败时，数据库可能已经是已支付。当前支付链没有持久化待发事件或自动补投。
   `CatalogService.place` 对下单事件有可选的可靠写入扩展点，默认 `CatalogRuntime`
   使用三参构造器，支付路径也不经过该扩展点。[仓储写回](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/repository/impl/MybatisPlusTradeOrderRepositoryImpl.java) · [实际提交点](ddd4j-sample-infrastructure-mybatisplus/src/main/java/io/ddd4j/sample/infrastructure/mybatisplus/MybatisPlusTradeSession.java)
5. **交付首次确认的快照。** 原键原金额返回 200，`paymentSnapshot()` 重建首次支付时的履约、退款和审计字段。新键或金额冲突返回
   409。按单号查询仍显示最近状态，未找到返回 404。HTTP
   不能依赖进程缓存回放支付响应。[支付路由策略](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/idempotency/CatalogPaymentIdempotencyPolicy.java) · [复读用例](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java)

对 2500 分订单，缺键返回 400，带键提交 2499 分返回 409。使用该键提交 2500 分首次成功。之后换键或改金额均返回
409。履约前后分别以原键原金额重试，响应都与首次成功完整相等，再查订单仍可见已履约状态。[探针中的支付请求序列](scripts/check_catalog_trade.py)

<a id="projection"></a>

## 如何读懂支付后的查询结果

普通入口读已提交的交易表。同步 CQRS 入口的 `CatalogCqrs.order` 对有效租户和订单号分派 `ProjectedTradeOrderQuery`，只查当前进程的
`CatalogOrderView`。订单刚创建时，普通查询可读，首次投影前的 CQRS 订单查询返回 404。若支付前已投影过，支付后的 CQRS
查询仍返回旧快照。调用显式投影端点后，`CatalogOrderView.rebuild` 在同一租户和订单号的 `compute`
中重新读取已提交订单并替换快照，随后才能读到新金额和状态。[读写入口](ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/endpoint/CatalogCqrs.java) · [视图重建和查询](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/CatalogOrderView.java)

重启会丢失进程内视图，保留下来的四表订单可以再次投影。这里既不订阅支付事件自动刷新，也没有从 EventStore
回放的步骤。修改支付事件监听器不能解决“已支付但 CQRS 仍显示待支付”。应先确认该租户、该订单在提交后是否重新投影。

### CQRS、事件历史和可靠投递分开选用

Vert.x CQRS 的 [ReactiveOrderView](ddd4j-sample-app/src/main/java/io/ddd4j/sample/app/projection/ReactiveOrderView.java)
使用同样的 `TradeOrderSnapshot`，对同一租户和订单串行重建。两种投影都以已提交的四表数据为准。普通样例不额外建事件表、Outbox、Inbox
或持久化检查点。

| 业务要解决的问题                       | 选择及边界                                                                                                                     |
|----------------------------------------|--------------------------------------------------------------------------------------------------------------------------------|
| 保存当前商品、订单和成交明细           | 本文的 `ddd4j-data-{技术}` 聚合仓储及四表，业务状态以提交结果为准                                                              |
| 从领域事件历史恢复聚合，按位置读取事件 | 另选 [事件存储](../ddd4j-data/AGENTS.md) 中的 `ddd4j-data-event-store-{技术}`。显式重建订单快照不要求事件溯源                  |
| 业务与待发消息同事务写入，消费端去重   | 另选 `ddd4j-data-mq-store-{技术}`，由 [MQ](../ddd4j-mq/AGENTS.md) 协调派发、确认和重试。确认消费事务、失败重投与重复消息的行为 |

三组工件的技术后缀均有 `jpa`、`mybatis`、`mybatisplus`、`panache`、`r2dbc`。选用一种聚合仓储不自动启用其余两组。
[ReliableOrderEndToEndTest](ddd4j-sample-app/src/test/java/io/ddd4j/sample/app/integration/ReliableOrderEndToEndTest.java)
使用独立测试记录和专用装配验证可靠投递。不能据此断言普通四表支付已有 Outbox 或已经完成五套可靠投递接入。

<a id="verification"></a>

## 维护时把改动放在哪里

- 全部宿主的金额、取消、履约或重试行为都要变，先看 `TradeOrder`
  和应用服务，保留同步与响应式的相同结果。只有某个适配器的读写不一致，先查它的行映射、条件、关联和事务。基础能力有共性缺口时，用可复现的契约单独说明，不为样例擅改五套基础模块。
- 同一订单仅在某个宿主返回异常，先比较原生路由、权限名、租户来源、幂等键是否交给四参入口，以及实际注入的普通、CQRS 或响应式
  API。线程切换后丢失身份，追踪宿主请求作用域及清理回调。[Web 请求边界](../ddd4j-web/AGENTS.md) · [主体与认证后端](../ddd4j-auth/AGENTS.md)
- 改动身份、金额或接口语义时，同时核对[商品交易规格](../docs/superpowers/specs/2026-11-25-catalog-trade-sample.md)
  和[普通业务仓储规格](../docs/superpowers/specs/2026-12-12-data-business-persistence-adapters.md)。启动参数写在
  README，宿主差异写入相应子指南，跨实现共用的业务约定留在这里。

### 从预期结果选回归入口

| 改动                        | 关键断言与入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
|-----------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 泛型、普通 CRUD、注册和关联 | [工单用例](../ddd4j-data/ddd4j-data-mybatisplus/src/test/java/io/ddd4j/data/mybatisplus/repository/WorkorderQueryContractTest.java) 覆盖配置更新和技师分页回填。[注册表用例](../ddd4j-core/src/test/java/io/ddd4j/core/ddd/repository/RepositoryRegistryTest.java) 用于核对作用域。另选对应基础模块的订单测试覆盖单条、批量、审计、逻辑删除、租户与回滚                                                                                                                                                                                                      |
| 四种同步实现                | [CatalogPersistenceAssertions](ddd4j-sample-testkit/src/main/java/io/ddd4j/sample/testkit/CatalogPersistenceAssertions.java) 由 ddd4j-sample-bootstrap、Javalin、Helidon 和 Quarkus 的测试分别调用。检查重复 SKU 导致父行回滚、OR 条件、排序、父子键、租户及两个事务并发支付只产生一次状态变化                                                                                                                                                                                                                                                               |
| R2DBC 与 Spring MVC         | [R2dbcCatalogTest](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/R2dbcCatalogTest.java) 在父子行写入后取消订阅，再用同一业务键写入。[SpringOrderHttpTest](ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/SpringOrderHttpTest.java) 检查 Servlet 请求线程与无鉴权入口。[SpringWebFluxHttpTest](ddd4j-sample-spring/src/test/java/io/ddd4j/sample/spring/webflux/SpringWebFluxHttpTest.java) 用 JPA 复读响应式写入。[VertxBasicMainTest](ddd4j-sample-vertx/src/test/java/io/ddd4j/sample/vertx/VertxBasicMainTest.java) 验证断连后的关停顺序 |
| 分层与事件                  | [CatalogArchitectureTest](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogArchitectureTest.java) 同时检查合法依赖和反向依赖被拒绝。[CatalogTradeTest](ddd4j-sample-bootstrap/src/test/java/io/ddd4j/sample/CatalogTradeTest.java) 覆盖支付重试、回滚和通知失败后的状态                                                                                                                                                                                                                                                                           |
| 切换宿主                    | 普通入口验证同库重读，CQRS 验证显式重建及重启，两个认证入口验证允许、拒绝、登出和异常清理。[HTTP 探针](scripts/check_catalog_trade.py) 会写入数据，只对专用样例库执行。按[跨宿主步骤](README.md#用同一笔订单核对五种实现)让五种实现接续处理同一订单，最后检查实付、履约、成交明细和跨租户 404                                                                                                                                                                                                                                                                |

在仓库根目录按[样例构建说明](README.md#回归与门禁)使用[本线 JDK](README.md#runtime-lines) 和 Docker。先检查模块与提供者，再从样例 POM
展开实际子模块，最后核对本次构建的报告。只构建聚合 POM、跳过测试或沿用旧报告都不能证明本次回归通过。

```sh
python3 scripts/verify-sample-persistence.py
projects=$(python3 -c 'import runpy; gate = runpy.run_path("scripts/verify-sample-persistence.py"); print(",".join(":" + name for name in gate["declared_modules"]()))')
./mvnw -B -nsu -pl "$projects" -am clean verify
python3 scripts/verify-sample-persistence.py --reports --archives
```

[工作流](../.github/workflows/verify.yml) 和[门禁自检](../scripts/test_sample_persistence.py) 共同维护这份约束。报告检查核对
20 个实体、10 对仓储的编译继承关系、响应式入口及具名测试。缺失、失败、跳过或用同名的其他类代替用例，都不能作为验收通过的依据。

`--archives` 核对四个 WAR 内的 XML、控制器和 `WEB-INF/lib`。普通 MVC 与 CQRS
不得带入鉴权后端，两个鉴权宿主只能带入各自的实现。WebFlux、R2DBC、测试容器、Servlet API 和测试工具不得进入 WAR。禁止可执行模块互引或引入
Boot 启动依赖。
在 JDK 8 上还要核对四个 Quarkus 1 宿主的 `target/quarkus-app/lib/main`。构建插件按 Jakarta 坐标解析 JPA 2.2.3，
运行包必须包含唯一一份提供 `javax.persistence.EntityManagerFactory` 的 API。测试类路径中有该类也不能替代打包检查。
