# 2.0.x 普通业务持久化适配

普通业务按访问技术选择 JPA、MyBatis、MyBatis-Plus、Panache、Jdbi 或 R2DBC 工件。六者共用业务表约定，领域事件存储和消息存储仍独立选用。

- 标准订单的五个审计属性为 `createdBy`、`createdTime`、`updatedBy`、`updatedTime`、`deleted`。初始操作人和删除标记缺省为 0，创建时间补齐为毫秒精度，首次插入的更新时间可空。更新时保留创建值并刷新更新时间。
- Panache 沿用脚手架的 Panache 实体继承，使用宿主注入的 Panache 仓储及事务。Jdbi 接入现有同步 Repository。R2DBC 采用独立的响应式入口，业务操作共用一条连接，错误或取消回滚，结束释放连接。
- 六种适配器的 `BaseRepositoryImpl` 均直接提供 `insertData(row)`、`findDataById(id)`、`updateDataById(id, row)`、`deleteDataById(id)`。更新只作用于显式主键定位的可见记录，输入对象携带的主键不参与定位。未命中时返回空结果，删除返回实际命中数。同步入口使用 `Optional`，R2DBC 使用 `Mono`，写入参与宿主事务。
- 普通子类接入实体、Mapper 或表与属性映射后可直接调用数据对象 CRUD。JPA 把可更新的基本属性应用到受管实体。MyBatis 复用业务 SQL，允写 null 的列在 SQL 中绑定。MyBatis-Plus 复用字段策略，对允许显式写 null 的列使用 `FieldStrategy.ALWAYS`。Panache、Jdbi 和 R2DBC 使用既有实体或列映射。各适配器保留原生主键、租户、审计和逻辑删除机制。
- 通过业务提供的主键映射定位当前租户的活动记录。不存在或不可见的记录不能通过更新变成插入，逻辑删除只影响当前租户。JPA 由具体业务仓储选择逻辑删除策略。
- 用同一份订单迁移验收插入和生成键、单条与批量更新、隔离、逻辑删除及事务回滚。MyBatis-Plus 继续按既有集合 Mapper 的事务语义验收，R2DBC 额外覆盖取消后唯一键锁释放。

## 聚合仓储的日常操作

业务调用以聚合根为参数。单条使用 `save`、`getById`、`saveOrUpdate`、`updateById`、`removeById`，集合使用 `saveBatch`、`listByIds`、`updateBatchById`、`saveOrUpdateBatch`、`removeByIds`。写入返回带主键的聚合，删除反映实际命中。同步查询缺失时 `getById` 返回 null，`getOptById` 返回空 Optional；R2DBC 查询以空信号表示。更新不能插入不可见记录。仓储的 `save`、`saveBatch` 专用于新增，更新未命中时同步返回 null，响应式查询和更新返回空。领域实例的 `aggregate.save()` 保留既有保存或更新语义。

Jdbi 和 R2DBC 的单表仓储从子类泛型取得聚合、持久化行和主键类型，构造器只接收宿主事务中的 Handle 或 Connection 及当前租户。行类名去掉尾部 PO 后按驼峰转下划线生成表名，`@Table(name = "…")` 可指定实际表名。默认主键为数据库生成的 id；聚合预分配的主键使用 `@Id`。显式标记的主键由数据库生成时，同时标记 `@Id` 和 `@GeneratedValue(strategy = GenerationType.IDENTITY)`。同名字段沿约定转换，异名列可用 `@Column(name = "…")` 或 `@DomainField(column = …)` 声明。

Jdbi 和 R2DBC 直接持久化聚合时沿用标准订单的五个审计字段。独立 PO 按自身及父类声明的字段管理创建和更新审计。两种写法的查询、更新与逻辑删除都按租户及活动标记过滤，默认使用表中的 `tenant_id` 和 `deleted`。已有业务表可通过 `@TenantId`、`@OnCreate`、`@OnUpdate` 声明租户及时间字段，在 `deleted` 属性上用 `@Column(name = "del_flag")` 映射非标逻辑删除列。Java 的 `transient` 字段与标记 `@Transient` 的字段跳过持久化。两个适配器只取 Jakarta Persistence 注解元数据，Jdbi 与 R2DBC 继续执行 SQL。更新保留原记录的主键、租户和创建审计。

可无参重建的单表聚合可直接作为行类型。值对象、关联明细或不可变构造使用独立 PO 与业务转换方法。Jdbi 的聚合实例方法可在事务内按作用域绑定仓储；R2DBC 在调用方返回的同一响应式链中读写。

实施范围为 `feature/2.0.x`。

## 普通仓储与声明式查询

六个适配器允许普通业务仓储只声明泛型并保留空类体。宿主在自己的事务内装配原生资源与租户。查询子类中与领域属性对应的非空字段产生等值条件，集合后缀 In/NotIn 产生集合条件，已有显式条件继续生效。分页、排序、关联选择和仓储引用不是业务列。仓储必须将筛选、租户、逻辑删除和分页下推至数据库，分页总数对应同一可见集合。

配置场景中同时存在不同编码以及其他租户的数据，按 configCode 读取后只更新本租户目标。技师场景在页内按请求批量加载预约，仅向当前页回填；未请求或空页时跳过加载。空仓储复用默认 CRUD，有关联的业务仓储只覆盖 fill。同步作用域退出后释放绑定；R2DBC 的查询、关联读取与写入都沿原事务连接返回 Publisher，包括错误与取消。保留已有构造器、主键读写与保存或更新语义。
