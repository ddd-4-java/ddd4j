# 三条维护线的五套事件与消息存储

业务表、事件流、消息投递三种职责都支持 JPA、MyBatis、MyBatis-Plus、Panache 和 R2DBC。按需引入，普通业务仓储不传递引入另外两组。每组在
Data 聚合与 BOM 中只发布这五个技术后缀。

- MyBatis 接替 Jdbi 的同步事件流和投影位置。保留聚合类型、标识、版本联合唯一性，全局位置唯一约束、UTC
  时间、强类型事件和因果元数据。单批原子追加，过期版本不重试，位置冲突只在独立事务中整体重试。检查点支持重启恢复、保存、归零、删除。
- MyBatis 接替 JDBC 消息存储。追加及去重与业务共享会话，禁止自动提交。重复消息不破坏消费事务。独立派发保留原租约、确认、重试、死信、重放、全局消息标识与租户记录规则。MyBatis-Plus
  可从业务 Mapper 取得同一会话，两组复用 SQL。
- Panache 复用 JPA 消息实体，业务操作要求宿主 JTA 事务。派发挂起外层事务并另启短事务，禁止在容器管理的实体管理器上开启资源本地事务。验证外层回滚与已完成派发相互独立。
- 退役 EventStoreDB 原生实现。同步 Relay 依赖 Core EventStore 与 MQ 发送接口，迁入 MQ
  Core。确认或明确无需发布后才推进，失败重读。原生修订号、系统流与全局游标不直接映射到关系表。旧数据需在源端停止写入后导出，按流及全局顺序导入并校验，单独重建检查点，禁止直接复用游标。
- 以模块清单、真实会话、数据库事务、Quarkus 容器、Relay 恢复与既有行为断言验证。三线验收固定各自提交，分别使用 JDK
  8、17、21。历史场景编号保留追溯，断言绑定当前实现。

## 三线验收边界

- 原 Jdbi 场景使用 MyBatis 事件存储验证事务、全局位置、重试分类和 UTC 时间戳。MyBatis-Plus 必须复用业务会话。
- 原 ESDB 元数据异常场景检查在反序列化前拒绝未知类型和缺失时间戳。PostgreSQL 实测因果标识、版本区间、全局分页和冲突整批回滚。全局读取包含起点，Relay
  记录下一条位置。SQL Relay 测试验证跳过和失败恢复。这些用例不证明 ESDB 客户端、原生元数据格式或游标兼容。
- JDK 8 线使用 javax 和 Quarkus 1 的 JTA 事务拦截器。JDK 17、21 线使用 Jakarta 和
  QuarkusTransaction。三线都验证外层回滚不会撤销已经完成的独立派发。
- 业务订单、消息可靠投递和真实云 Broker 分别验收。容器内测试通过不能代替云端验收报告。

## 2.0.x 的同框架基础层

- 五个基础模块以 JAR 形式提供持久化能力。十个存储模块各自直接依赖对应的基础 JAR，继续由 ddd4j-data
  聚合和管理构建。基础模块不得反向引用事件或消息存储。
- 业务聚合、事件历史、检查点和消息投递共享框架的资源管理。事件表保持流版本唯一和只追加语义，检查点继续按流定位，消息按全局消息键去重。不能把持有事务资源的仓储实例注册为全局业务仓储。
- 参与事务的操作不得自行提交、关闭调用方资源。独立派发使用独立事务。MyBatis-Plus 从业务 Mapper 取得会话，Panache
  使用容器事务，R2DBC 在订阅时获取连接，在失败和取消时回滚释放。
- 验收同时检查依赖方向、资源所有权、真实 SQL 和异常路径。仅增加依赖声明或空父类不能证明已经复用。

### 2.0.x JPA 事件与投影仓储

- JPA 仓储分离接口和实现。接口 `JpaStoredEventRepository` 直接继承
  `JpaAggregateRepository<StoredEventRecord, StoredEventEntity, StoredEventQuery, StoredEventEntityId>`，只增加
  `lockLatestPosition()` 和 `nextPosition()`。实现类 `JpaStoredEventRepositoryImpl` 直接继承相同泛型的
  `BaseRepositoryImpl` 并实现 `JpaStoredEventRepository`。反射检查两条直接关系、四个类型实参及接口声明的方法。
- `JpaAggregateRepository` 继承 Core 的聚合 CRUD 与模型映射契约，保留原有事务静态入口。原来的通用 JPA 实现由
  `AbstractJpaAggregateRepository` 承接。JPA 的 `BaseRepositoryImpl` 只调整父类引用，五套业务仓储的 CRUD 逻辑不变。
- 事件实现复用 `count`、`findList` 和 `insertData`，按当前租户限制可见性，禁止通过通用写入接口改写历史。JPA
  事件仓储承接流版本查询、位置锁、位置分配和追加。每个非空批次通过版本校验后锁定一次已有末行，再分配位置并写入。空表仍依赖唯一约束。自定义仓储接管全部事件查询。
- 事件适配器保留独立事务、本地参与、托管参与三种模式。共享的事务检查和独立执行由 JPA 基础模块提供，移除 JpaStore。JPA
  消息入口只调整事务调用。Panache 事件存储同步表映射与读写，保留本地事务和独立 JTA 事务的边界。
- JPA 事件存储与投影检查点共用根包 `io.ddd4j.data.event.store.jpa`。根包提供 `JpaEventStore` 与 `JpaProjectionCommitter`
  ，两类实体放在 `entity`，两类仓储实现放在 `repository.impl`。生产代码、测试、实体扫描、架构规则与验收报告同步迁包，不保留旧包转接类。
- `EntityManagerProjectionPositionRepository` 吸收 JpaProjectionPositionStore
  的操作，保留分离快照、缺行归零、事务内刷新和条件提交。检查点表、事务归属与事件追加规则不变。
- CI 校验生产调用、直接依赖及退役类不得重现。验证自定义仓储、并发位置、事务失败、检查点竞争及宿主接线。JPA 的直接继承与实际调用是其余框架的验收基准。

### 2.0.x 四套基础仓储的继承与调用

- MyBatis、MyBatis-Plus、Panache 和 R2DBC 均由 `XxxAggregateRepository` 定义契约。`AbstractXxxAggregateRepository` 保留原有业务实现，`BaseRepositoryImpl` 继续支持业务子类直接继承。保留 Mapper 和主键泛型约束、原业务注册范围、事务与填充语义。R2DBC 查询和写入继续返回 Publisher。
- 每套框架的事件、Inbox、Outbox 均提供明确绑定的仓储接口。接口直接继承本技术的契约，实现直接继承本技术的 `BaseRepositoryImpl` 并实现对应接口。入口必须真正使用这些仓储。Plus 可共享原生 SQL，Panache 可共享 JPA 的消息映射与条件更新。
- 专用仓储复用父类写入能力，按原事务完成追加或登记。禁止经通用更新、删除、批量覆盖绕过事件版本、去重或派发租约。事务范围内的会话、连接或实体管理器不得注册为全局仓储。
- CI 验证直接父接口、父类、泛型绑定、真实调用及业务回归。只有依赖、同名目录或仅持有委托对象均不足以通过。

### 2.0.x 其余四套事件存储与五套消息存储

- 事件及投影使用同一技术根包 `io.ddd4j.data.event.store.{framework}`。事件入口与条件提交器放在根包，实体、Mapper、仓储实现分别归入 `entity`、`mapper`、`repository.impl`。测试、CDI 引用、架构规则、报告路径一起迁移。
- 事件入口负责序列化、版本冲突和事务编排。仓储负责实际读写。流版本按租户与类型化标识校验，位置在全表分配。MyBatis 会话、Panache JTA 与 R2DBC 订阅连接均不能发布为全局业务仓储。
- 消息入口保留原构造方式和消息契约。数据库实现分离消息行映射和事务控制，全局消息键、去重保存点、条件领取和重试状态不变。MyBatis-Plus 借用业务 Mapper 会话并复用原生 Mapper，Panache 复用 JPA 实体和持久化实现，保留容器事务边界。
- JPA、MyBatis 和 R2DBC 的消息入口经 `repository` 接口访问 `repository.impl` 中的 Inbox 和 Outbox 实现。MyBatis 分开维护两组 Mapper 与 XML。消费去重使用原会话的保存点，领取后的行解码失败应回滚整批领取。
- 保留已有五套业务仓储实现和表结构。MyBatis 的事务与 Mapper 注册改用组合，R2DBC 的事务和参数绑定由基础模块提供。禁止恢复通用 `MybatisStore`、`R2dbcStore` 父类，禁止为补齐目录复制 SQL 或增加占位类型。
- 按十个模块检查真实依赖、源码和字节码。回归覆盖五种实现共表续写、投影重启与抢占、消费回滚、独立派发、租约、重放、响应式取消及订单端到端投递。

### 2.0.x 事件表与租户

- 沿用 DDD4J_EVENT_STORE。物理标识采用 tenant_id 和 id。JPA 事件实体和主键继承 TenantAwareEntity、TenantAwareId，复用雪花 ID
  和五个审计字段。流唯一键为 tenant_id、aggregate_type、aggregate_id、version，position 保持全表唯一。
- 相同聚合标识在不同租户独立递增版本。读取、查询和重放限定当前租户，跨租户位置分配仍须串行化。不允许从通用仓储入口覆盖、删除或逻辑删除已提交事件。默认单租户入口继续可用，切换请求不能沿用上一请求的租户。
- 验收包含真实主键读回、并发追加、审计字段、租户内版本冲突、跨租户读取隔离、独立/参与/托管事务。存量库需显式迁移，不由框架启动时改写旧表。
- 五套适配器使用相同的物理主键、流唯一键和类型化聚合标识。MyBatis-Plus 复用 MyBatis SQL，Panache 保留原生映射，R2DBC 在订阅时从
  Reactor Context 读取租户。同步入口从 ThreadContext 读取租户。对同一条流换适配器后仍能续写。
- 同一张表上五种实现可轮流追加、重放和限量读取。非正的读取数量必须失败，MySQL 大小写不同的租户不得互相读取。保留 MyBatis
  读回标识的 Java 序列化契约。
- 行标识沿用有效的本机雪花节点号。地址末字节超出 5 位范围时使用 Hutool 默认节点选择，不能因节点号越界阻断事件追加。宿主仍须确保各节点的分配不冲突。
