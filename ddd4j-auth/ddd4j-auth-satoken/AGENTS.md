# ddd4j-auth-satoken

Sa-Token 登录主体、JWT 与多实例注册。

## 实现与调用

从 [SaTokenSecurityConfigurer](src/main/java/io/ddd4j/auth/satoken/config/SaTokenSecurityConfigurer.java)、[SaTokenSubject](src/main/java/io/ddd4j/auth/satoken/subject/SaTokenSubject.java)、[SaTokenSubjectProvider](src/main/java/io/ddd4j/auth/satoken/subject/SaTokenSubjectProvider.java) 进入。

修改 `SaTokenSecurityConfigurer` 时，核对公开入口 `configure` 的调用方。

修改 `SaTokenSubject` 时，核对公开入口 `login`、`logout`、`kickout`、`refresh` 的调用方。

## 并发登录

关闭并发登录后，`AuthReplacedLoginExitMode.NEW_DEVICE` 保留新登录，`OLD_DEVICE` 保留旧会话并拒绝新登录。保留新登录时，`CURRENT_DEVICE_TYPE` 只挤掉同类型设备，`ALL_DEVICE_TYPE` 会使其他类型设备的旧令牌一并失效。由 Sa-Token 执行会话变更。

## 回归

- [SaTokenSecurityConfigurerTest](src/test/java/io/ddd4j/auth/satoken/config/SaTokenSecurityConfigurerTest.java) 中可从 `configure_shouldInstallNamespacedSessionConfiguration`、`configure_shouldRejectJwtWithoutProductionSecret` 定位断言。

- [SaTokenSubjectDataBridgeTest](src/test/java/io/ddd4j/auth/satoken/subject/SaTokenSubjectDataBridgeTest.java) 中可从 `getPermissionListDelegatesToDataProvider`、`getPermissionListReturnsEmptyForUnknownAccount` 定位断言。

- [SaTokenSubjectLifecycleTest](src/test/java/io/ddd4j/auth/satoken/subject/SaTokenSubjectLifecycleTest.java) 中可从 `loginBuildsFullSessionFromConfig`、`loginWithoutSessionConfigUsesDefaults` 定位断言。

```sh
./mvnw -pl ddd4j-auth/ddd4j-auth-satoken -am -Dtest=SaTokenSecurityConfigurerTest,SaTokenSubjectDataBridgeTest,SaTokenSubjectLifecycleTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-auth/ddd4j-auth-satoken -am verify
```

使用令牌会话隔离数据访问时，注册 `SaTokenDataSubjectProvider`。通过 `SaTokenDataIdentity.bindCurrentRequest()` 绑定已验证的租户、应用及用户，再用 `current()` 读取。权限和角色查询须沿用当前认证域。变更后运行 `SaTokenDataIdentityContractTest` 和 `SaTokenSubjectDataBridgeTest`。
