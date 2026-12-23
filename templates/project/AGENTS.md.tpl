# @@artifact@@ 业务开发指南

本工程使用 JDK 17、DDD4J @@version@@ 和 MyBatis-Plus。主包为 `@@package@@`。先看 [POM](pom.xml)、[业务入口](src/main/java/@@package_path@@/application/ConfigService.java) 和[事务装配](src/main/java/@@package_path@@/infrastructure/ConfigSession.java)。若已提供 `ddd4j-development` 技能，先读取它。没有安装技能也可按本文件完成开发与审查。

## 八条核心设计原则

| 编号 | 业务开发标准 | 本项目的执行位置 |
|---|---|---|
| DDD4J-01 | @@DDD4J-01@@ | [Config.changeValue](src/main/java/@@package_path@@/domain/model/Config.java) 拒绝空白值，同值重试不写库。 |
| DDD4J-02 | @@DDD4J-02@@ | [ConfigQuery](src/main/java/@@package_path@@/domain/query/ConfigQuery.java) 用 configCode 定位一条配置，用 parentId 筛选子配置。唯一查询前校验编码，零条拒绝，多条报错。 |
| DDD4J-03 | @@DDD4J-03@@ | [ConfigRow](src/main/java/@@package_path@@/infrastructure/entity/ConfigRow.java) 只声明自增主键和业务列。租户、创建、更新和删除标记由基础实体提供。 |
| DDD4J-04 | @@DDD4J-04@@ | [技术接口](src/main/java/@@package_path@@/infrastructure/repository/ConfigRepository.java) 与[实现](src/main/java/@@package_path@@/infrastructure/repository/impl/ConfigRepositoryImpl.java) 以相同顺序绑定 Mapper、聚合、行、Query 和 ID。 |
| DDD4J-05 | @@DDD4J-05@@ | [ConfigSession.execute](src/main/java/@@package_path@@/infrastructure/ConfigSession.java) 在事务内用 withRepository 绑定当前实例。ConfigQuery 和 Config.update() 都解析到该会话，退出恢复外层实例。 |
| DDD4J-06 | @@DDD4J-06@@ | [ConfigMapper](src/main/java/@@package_path@@/infrastructure/mapper/ConfigMapper.java) 无需自定义 SQL。写入使用继承的 save、updateById、removeById。模型 save 可能新增，不用它代替只更新。 |
| DDD4J-07 | @@DDD4J-07@@ | [fillParents](src/main/java/@@package_path@@/infrastructure/repository/impl/ConfigRepositoryImpl.java) 仅对请求 parent 的当前页按批去重查询。决定业务合法性的必需明细要在返回聚合前恢复。 |
| DDD4J-08 | @@DDD4J-08@@ | [架构用例](src/test/java/@@package_path@@/ArchitectureTest.java) 禁止领域层依赖宿主、ORM 和注册表。更换宿主复用聚合决策，替换事务入口与映射。 |

## 十条审查标准

审阅实际变更，在合并请求中给出适用用例、结果和未验证项。运行 `python3 scripts/verify.py`。审查建议本身不授权修改业务或发布。

| 编号 | 问题 | 可核对的证据 |
|---|---|---|
| R01 | @@R01@@ | inheritedCrudAndAudit 使用父类读写。新增转调方法须说明它补足的业务语义。 |
| R02 | @@R02@@ | declaredFilterAndStrictCardinality 检查无匹配、多匹配、空白编码和字段命中。分页需稳定排序并保持总数。 |
| R03 | @@R03@@ | aggregateRejectsBlankValueAndIgnoresRetry 在无 ORM 的聚合上验证非法值和重复请求。 |
| R04 | @@R04@@ | inheritedCrudAndAudit 对照[测试表](src/test/resources/config.sql)核对自增 ID、租户、创建信息、更新时间及逻辑删除。 |
| R05 | @@R05@@ | scopedRegistryRestoresOuterSession 验证模型和查询的反向查找、嵌套异常恢复及会话退出。 |
| R06 | @@R06@@ | fillsOnlyRequestedPageInOneBatch 用真实 SQL 区分未请求零次、请求一次以及重复父键去重。 |
| R07 | @@R07@@ | rollbackAndTenantIsolation 验证跨租户读写、失败回滚及上下文清理。新增外部副作用须另验提交后失败和重试。 |
| R08 | @@R08@@ | domainStaysIndependentOfHostAndData 检查全部生产类。换技术还须用同一输入核对状态、错误和事件。 |
| R09 | @@R09@@ | 在[变更说明](.github/PULL_REQUEST_TEMPLATE.md)中对比实际调用，说明删除新增抽象的影响。由审阅者判断。 |
| R10 | @@R10@@ | 按 [README](README.md) 从独立检出运行验证。审阅者复核新同事能否独立找到依赖、装配和失败路径。 |

## 加入 HTTP 与运行框架

本工程内置同步会话和业务用例，默认不启动 Web 容器。保持简单项目的现有模块数量，在确有运行需求时按下列边界扩展。

- 在 `adapter.web` 中接收请求、绑定参数和映射响应。控制器或资源接收宿主装配好的用例，不自行读取数据库配置、创建服务或开启额外事务。
- 在 `start` 或框架原生入口选择技术实现，注册过滤器，绑定已认证的租户，管理数据源、会话和关闭顺序。多个宿主确实共享装配逻辑时，将其抽到 `bootstrap`。领域层不得依赖这三类代码。
- 普通 Spring MVC 入口可使用 Spring Framework 与 Servlet。需要演示多种鉴权时为 Sa-Token、Shiro 分别设置独立入口，共享领域和用例。只在明确选择 Spring Boot 时引入对应 starter。独立 WebFlux 入口配合 R2DBC，避免同步会话进入响应式请求链。
- 验证允许、拒绝、跨租户访问和请求结束后的身份清理。无鉴权示例只用于本地，客户端给出的租户标识不构成授权依据。

## 扩展边界

- 业务模型和查询置于 domain，应用层协调行为。默认映射不满足时才定制 DomainObjectMapper。只有确实需要事务内资源或关联填充才添加对应代码。
- 认证后由宿主传入租户，拒绝空租户。新表先检查主键、五个审计字段和逻辑删除规则。生产审计人由宿主提供，不能把测试默认值当真实用户。
- 当前入口每次独占同步会话。已有容器事务时复用其 Mapper 和提交点，禁止再开独立事务。切换 R2DBC 时使用响应式仓储和订阅上下文，验证错误与取消回滚，禁止阻塞桥接。
- 新业务替换配置示例时同步更新[契约测试](src/test/java/@@package_path@@/ConfigContractTest.java)、[报告清单](scripts/verify.py)与本指南。保留等价成功和失败场景，不允许跳过、空报告或只改文字过关。
