# 五种事件存储共用一张表

`feature/2.0.x` 中的 JPA、MyBatis、MyBatis-Plus、Panache 和 R2DBC 读写同一份 `DDD4J_EVENT_STORE`
。在同一业务流上切换实现，不需要复制历史或重排位置。新建库可用 [MySQL 脚本](mysql/V2026_12_14_1__create_event_store.sql)
或 [H2 与 PostgreSQL 脚本](standard/create_event_store.sql)。已有旧表的库须先进行下面的离线迁移。

| 需要确定的内容         | 数据库约束和使用方式                                                                                                                                                              |
|------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 找到一行               | `(tenant_id, id)` 是复合主键。`id` 为雪花标识，不能用它推断事件发生次序。                                                                                                         |
| 判断版本是否冲突       | `(tenant_id, aggregate_type, aggregate_id, version)` 唯一。`aggregate_id` 保存 `asTypedString()`，例如 `OrderId:order:one`。同一聚合在不同租户均可从版本 1 开始。                 |
| 找到下一批             | `position` 全表唯一。`readAll(fromPosition, limit)` 包含起点，仅返回当前租户的事件。读取到 2、6 后从 7 继续。不能按收到的条数累加游标，也不能让不同租户共用检查点。               |
| 区分发生时间和入库时间 | `timestamp` 是事件发生时刻，`created_time` 是 UTC 入库时间。事件默认由系统记录，`created_by`、`updated_by` 和 `deleted` 为 0，`updated_time` 为空。审计映射不授予改写历史的权限。 |

## 宿主接入

同步请求在 `ThreadContext` 作用域中绑定 `ContextConstants.TENANT_ID`，请求结束后关闭作用域。R2DBC 在订阅时优先取 Reactor
Context 中的同名键，缺少时回退到订阅线程的上下文。无租户的调用只访问保留分区 `__ddd4j_default__`。显式传入保留值、空白、带首尾空格或超过
32 个字符的标识会失败。MySQL 使用 `utf8mb4_bin` 保护大小写不同的标识，宿主自行建表也须保留这一点。

所有读写方须使用兼容的事件类型、序列化器和标识格式。R2DBC 读取前用 `EntityIdRegistry.register` 注册业务聚合标识类型。
`OrderId:order:one` 的注册键是 `OrderId`，传给工厂的原始值是 `order:one`。原生 MyBatis 会话和 Plus 业务 Mapper
参与外部事务时不建表。生产库建议由宿主先执行对应方言的脚本，避免 ORM 自动生成的字符集或约束名称影响并发重试。脚本打包在
`io/ddd4j/schema/event-store/`，不会自动注册成宿主的 Flyway 迁移。

## 三列旧主键的存量库如何切换

1. 停止旧版和新版写入、投影任务及 Relay，备份原表和检查点。按源系统记录每条流的行数、最高版本、全局位置及事件标识，确认恢复点。
2. 在隔离库或新表按目标结构建表。按可信业务归属回填租户。只有原来确实无租户的业务可以使用保留分区。无法确认归属或一条旧流混有多个租户时暂停该流迁移，不能从当前请求推断历史归属。
3. 逐行生成新的行 ID。旧版同步适配器可能只保存原始标识，须按实际业务标识类型补前缀。旧 R2DBC 数据可能已包含前缀，不得重复添加。不能仅根据冒号或
   `aggregate_type` 判断类型。补齐缺失的聚合类型，校验转换后标识不超过 255 个字符。
4. 保留原始 `version`、`position`、事件 ID、关联与因果标识、事件类型、载荷和发生时间。按可追溯的来源补录创建时间，确无记录时由宿主确定并记录回填依据。保留已知审计信息，未知系统操作者用
   0。核对无重复流版本、版本从 1 连续递增、全局位置唯一、行数和载荷与源数据一致。
5. 使用独立的租户检查点验证重放、分页和追加冲突。原先共享的投影或 Relay
   游标不能直接复制给各租户，先核实各自最后成功处理的位置。切换所有写入方后恢复任务。出现问题时冻结增量，核对切换后的新事件，再按备份和增量恢复。禁止新旧写入方混跑。

`CREATE TABLE IF NOT EXISTS` 不会修改旧表。本次变更不迁移投影检查点表、Inbox 或
Outbox。可参考[五种适配器交替写入与重放的测试](../../ddd4j-data-event-store-panache/src/test/java/io/ddd4j/data/event/store/panache/SharedEventTableTest.java)。
