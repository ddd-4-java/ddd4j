# 单表聚合的关系映射

本工件供 Jdbi 与 R2DBC 适配器共享单表映射。应用选择对应的驱动适配器，在业务仓储中声明 `BaseRepositoryImpl<聚合, 持久化行, 默认查询, 主键>`，由宿主通过 `BaseRepositoryImpl.bind(业务仓储.class, 事务资源, 租户)` 创建实例。[Jdbi 接入](../ddd4j-data-jdbi/AGENTS.md) · [R2DBC 接入](../ddd4j-data-r2dbc/AGENTS.md)

行类名去掉末尾 PO 后按驼峰转下划线得到表名，例如 `TradeOrderPO` 对应 `trade_order`。既有表通过 `@Table(name = "…")` 声明真实表名。默认主键为自增 `id`，宿主预分配的主键可在行字段标记 `@Id`。显式指定数据库生成主键时使用 `@Id` 和 `@GeneratedValue(strategy = GenerationType.IDENTITY)`。行字段可用 `@Column(name = "…")` 指定列名，直接映射的聚合也可使用 `@DomainField`。Java 的 `transient` 字段与标记 `@Transient` 的字段排除在映射之外。Jakarta Persistence API 仅提供注解元数据。Jdbi 使用 Handle，R2DBC 通过传入的连接绑定参数并返回发布者。

直接持久化聚合时，沿用订单表的 `tenant_id` 及五个审计字段 `created_by`、`created_time`、`updated_by`、`updated_time`、`deleted`。独立 PO 按自身及父类声明的字段管理创建和更新审计。两种写法的读、改、删始终过滤租户及活动标记，默认列为 `tenant_id`、`deleted`。已有业务表可用 `@TenantId` 标记租户字段，在 `deleted` 属性上用 `@Column(name = "del_flag")` 对应实际删除列，`@OnCreate`、`@OnUpdate` 标记实际创建和更新时间。更新时间字段同时标记 `@OnCreate` 和 `@OnUpdate` 时，新增会补齐该时间，更新时重新写入。仅用于更新的时间字段允许首次插入为空。活动行的删除标记为 0，删除后为 1。新增使用仓储绑定的租户，更新保留创建审计。[内部列映射](src/main/java/io/ddd4j/data/relational/internal/RowMapping.java)

维护者调整列识别或写入语义时，须同时核对同步与响应式订单用例，包括生成主键、业务主键、空值更新、租户隔离、逻辑删除和事务回滚。[Jdbi 订单用例](../ddd4j-data-jdbi/src/test/java/io/ddd4j/data/jdbi/OrderJdbiTest.java) · [R2DBC 订单用例](../ddd4j-data-r2dbc/src/test/java/io/ddd4j/data/r2dbc/OrderR2dbcTest.java)

声明字段与 Lambda 条件统一来自 Core 的 `Query.getWhereConditions()`。两个驱动对同一份条件生成过滤、排序、计数和分页语句，列名来自持久化元数据，条件值按驱动占位符绑定。关联装配由调用方按需选择，适配器等当前页主记录就绪后交给业务仓储。实体查询读取完整行。带别名的选列、计数、求和及分组由 `RowMapping` 生成统计列和分组条件，Jdbi 和 R2DBC 按选列位置取值。JPA 和 Panache 复用 `JpaCriteriaQueries.project`。统计查询沿用实体的可见范围，直接返回结果键值，无须构造聚合或回填关联。复杂联表和数据库特有表达式交给专用读模型。
