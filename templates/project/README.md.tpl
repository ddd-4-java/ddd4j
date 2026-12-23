# @@artifact@@

`@@group@@:@@artifact@@` 是可独立构建的业务模块。使用 JDK 17、Python 3.9+ 和随附 Maven Wrapper。运行 `python3 scripts/verify.py`，首次构建需要能解析 [POM](pom.xml) 中的 DDD4J @@version@@、Easy4J 与公开依赖。若使用私服，在本机配置 Maven settings，CI 可配置只读的 Base64 编码 `MAVEN_SETTINGS_XML` 密钥。不要提交凭据。没有依赖访问权时构建会失败。

## 从首次变更开始

以 [ConfigContractTest](src/test/java/@@package_path@@/ConfigContractTest.java) 为入口。用 H2 创建隔离的工作配置表，复用 [ConfigSession](src/main/java/@@package_path@@/infrastructure/ConfigSession.java) 执行下列操作。生产环境由宿主提供已认证租户、数据源、驱动、表迁移与审计人。

```java
ConfigSession sessions = new ConfigSession(ConfigSession.configure(dataSource));
Config changed = sessions.execute(tenant, repo -> ConfigService.changeValue("dispatch", "active"));
```

```mermaid
flowchart LR
    A[宿主传入租户] --> B[打开会话并绑定仓储]
    B --> C[按编码严格查询]
    C -->|唯一命中| D[聚合校验新值]
    D -->|发生变化| E[按主键更新]
    D -->|同值| F[提交并清理]
    E -->|命中| F
    C -->|缺失或重复| G[异常回滚并清理]
    D -->|非法值| G
    E -->|未命中| G
```

默认构建执行 [Clean 架构检查](src/test/java/@@package_path@@/ArchitectureTest.java)和真实数据库操作。验证脚本另查[八条原则与十条审查标准](AGENTS.md)及必需测试的 Surefire 报告。单独运行 `./mvnw -Dtest=ConfigContractTest test` 可定位业务问题。H2 不能证明目标数据库的锁和隔离级别。该构件由宿主调用，不含独立 HTTP 服务。
