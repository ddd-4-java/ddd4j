# ddd4j-auth-satoken

## 把 DDD4J 的当前主体绑定到 Sa-Token

Core 只约定主体能提供哪些身份、会话和授权操作。这个后端决定从哪套 StpLogic
和凭据取得它们。[SubjectKit.getSubject](../../ddd4j-core/src/main/java/io/ddd4j/core/util/SubjectKit.java)
可能先取到请求已绑定的主体，也可能通过 provider
进入 [SaTokenSubject](src/main/java/io/ddd4j/auth/satoken/subject/SaTokenSubject.java)。例如需要验证一个外来凭据时，应沿
`verify` 的校验路径查看签名、realm 和身份约束，不能把当前线程已登录当作对该凭据的验证。

装配时由 [SaTokenSecurityConfigurer.configure](src/main/java/io/ddd4j/auth/satoken/config/SaTokenSecurityConfigurer.java)
创建配置对应的逻辑。[SaTokenRuntimeRegistration.start](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/config/SaTokenRuntimeRegistration.java)
安装本实例的组件，`close` 恢复其所拥有的设置。一个 JVM 里启动两个示例时，应用 A 的密钥和权限提供器不应成为应用 B
的验证条件。请求作用域由原生接入层建立，后端负责根据该作用域解释 Sa-Token 的身份。

每个逻辑实例应使用自己的签名密钥。有效签名之外还须验证 issuer、audience 和 realm。改变实例注册顺序时核对会话配置的覆盖和恢复，避免一个
realm 的凭证在另一个 realm 生效。

## 并发登录

关闭并发登录后，`AuthReplacedLoginExitMode.NEW_DEVICE` 保留新登录，`OLD_DEVICE` 保留旧会话并拒绝新登录。保留新登录时，
`CURRENT_DEVICE_TYPE` 只挤掉同类型设备，`ALL_DEVICE_TYPE` 会使其他类型设备的旧令牌一并失效。由 Sa-Token 执行会话变更。

## 按改动定位源码

| 源码入口                                                                                                                                                                                                                 | 维护时关注的行为                                                                                                    |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| [SaTokenSecurityConfigurer](src/main/java/io/ddd4j/auth/satoken/config/SaTokenSecurityConfigurer.java)                                                                                                                   | 从配置进入认证后端，核对实际启用的选项如何落到 Sa-Token 组件。                                                      |
| [SaTokenRuntimeRegistration](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/main/java/io/ddd4j/auth/satoken/config/SaTokenRuntimeRegistration.java) | 多个容器共存时，从注册对象追到关闭动作，记录哪个实例有权释放当前设置。                                              |
| [SaTokenSubject](src/main/java/io/ddd4j/auth/satoken/subject/SaTokenSubject.java)                                                                                                                                        | 核对当前 token 对应的主体，以及校验请求中的身份约束。排查错误接受 token 时保留原始 issuer、audience 和 realm 条件。 |

## 排查顺序

先判断故障发生在主体解析还是运行时注册。前者需要同请求的 token 和校验参数，后者需要两个注册实例及关闭顺序。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                                                                                                                                                      |
|--------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 会话配置覆盖及自有组件恢复     | [SaTokenRuntimeRegistrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/test/java/io/ddd4j/auth/satoken/config/SaTokenRuntimeRegistrationTest.java) · `sessionConfigOverridesDefaultsAndRestoresOwnedComponents` |
| 各实例使用自己的密钥签发并验证 | [Ddd4jStpLogicJwtForSimpleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/test/java/io/ddd4j/auth/satoken/config/Ddd4jStpLogicJwtForSimpleTest.java) · `eachInstanceIssuesAndValidatesWithItsConfiguredKey`         |

## 回归

优先运行 [Ddd4jStpLogicJwtForSimpleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/test/java/io/ddd4j/auth/satoken/config/Ddd4jStpLogicJwtForSimpleTest.java)、[SaTokenRuntimeRegistrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-satoken/src/test/java/io/ddd4j/auth/satoken/config/SaTokenRuntimeRegistrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-auth/ddd4j-auth-satoken -am -Dtest=Ddd4jStpLogicJwtForSimpleTest,SaTokenRuntimeRegistrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-auth/ddd4j-auth-satoken -am verify
```
