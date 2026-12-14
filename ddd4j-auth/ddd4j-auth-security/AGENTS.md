# ddd4j-auth-security

## Authentication 如何成为当前 Subject

这个模块供已经使用 Spring Security 的应用复用 DDD4J
的主体接口。[SubjectKit.getSubject](../../ddd4j-core/src/main/java/io/ddd4j/core/util/SubjectKit.java) 请求 provider
时，[SecuritySubjectProvider.getSubject](src/main/java/io/ddd4j/auth/security/subject/SecuritySubjectProvider.java)
提供 [SecuritySubject](src/main/java/io/ddd4j/auth/security/subject/SecuritySubject.java)，后者读取 SecurityContext 的
Authentication，并把 principal、authorities 和匿名状态转换为核心接口的返回值。一次调用产生的权限判断取决于当前上下文中的认证对象。

`SecuritySubject.verify(String)` 的现有实现返回当前 principal，`login` 设置当前 SecurityContext。需要校验请求携带的 Bearer
token 时，应查应用前面的 Spring Security 认证链和实际凭据校验器。不能把这个桥接方法视作独立验签服务。登录状态正确但 HTTP
错误体不符时再看 [SecurityExceptionHandler](src/main/java/io/ddd4j/auth/security/handler/SecurityExceptionHandler.java)
，认证后端与响应翻译是两个不同的修改点。

Spring Security 的匿名 token 也可出现在 SecurityContext 中，读取到 Authentication 对象仍需判断是否为匿名。错误映射分别验证认证异常的
401 和锁定账号的 403。

## 按改动定位源码

| 源码入口                                                                                               | 维护时关注的行为                                                                         |
|--------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [SecuritySubjectProvider](src/main/java/io/ddd4j/auth/security/subject/SecuritySubjectProvider.java)   | 从当前 Spring Security 上下文追到返回的主体，检查缺少认证对象和匿名认证两种输入。        |
| [SecuritySubject](src/main/java/io/ddd4j/auth/security/subject/SecuritySubject.java)                   | 修改角色或权限判断时保留原始 Authentication，逐项核对它暴露的 principal 和 authorities。 |
| [SecurityExceptionHandler](src/main/java/io/ddd4j/auth/security/handler/SecurityExceptionHandler.java) | 拒绝访问后的响应在异常映射处检查。修改状态和错误体时也要核对接入层使用的异常类型。       |

## 排查顺序

主体属于当前请求的安全上下文。排查串用户时要保留连续请求的认证对象及清理顺序。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                                                                                                                                              |
|------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 未登录时主体接口返回的默认值 | [SecuritySubjectTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-security/src/test/java/io/ddd4j/auth/security/subject/SecuritySubjectTest.java) · `defaultsWhenNotLoggedIn`                             |
| 认证异常对应 HTTP 401        | [SecurityExceptionHandlerTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-security/src/test/java/io/ddd4j/auth/security/handler/SecurityExceptionHandlerTest.java) · `authenticationExceptionReturns401` |

## 回归

优先运行 [SecuritySubjectTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-security/src/test/java/io/ddd4j/auth/security/subject/SecuritySubjectTest.java)、[SecurityExceptionHandlerTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-security/src/test/java/io/ddd4j/auth/security/handler/SecurityExceptionHandlerTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-auth/ddd4j-auth-security -am -Dtest=SecuritySubjectTest,SecurityExceptionHandlerTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-auth/ddd4j-auth-security -am verify
```
