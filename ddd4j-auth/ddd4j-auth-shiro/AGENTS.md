# ddd4j-auth-shiro

## 谁拥有当前的 Shiro 身份

此模块让调用 [SubjectKit](../../ddd4j-core/src/main/java/io/ddd4j/core/util/SubjectKit.java) 的领域应用读取 Shiro
已建立的主体和会话。以 [NativeSubjectConfiguration](../../ddd4j-samples/ddd4j-sample-micronaut-shiro/src/main/java/io/ddd4j/sample/micronaut/shiro/NativeSubjectConfiguration.java)
为例，原生装配提供 [ShiroSubjectProvider.getSubject](src/main/java/io/ddd4j/auth/shiro/subject/ShiroSubjectProvider.java)
，应用通过 [ShiroSubject](src/main/java/io/ddd4j/auth/shiro/subject/ShiroSubject.java) 把角色和权限检查交还当前 Shiro
Subject。选择 Realm、建立会话、绑定和恢复线程状态需要由采用该后端的接入代码完成。

有一个会影响调用方设计的差别。`getPrincipalByLoginId` 会比对当前 principal 的登录 ID，而带 loginId 的 `isPermitted`
重载实际委托给当前主体。要查询另一个账号的权限，需要能够按账号读取数据的服务。排查越权误判时同时记录目标账号与当前
principal。

ShiroSubject 将权限判断委托给当前 Shiro 主体。含 loginId 的 isPermitted 重载仍然查询当前主体，不能作为跨账号权限查询入口。改登录或会话时跑无
SecurityManager、匿名、设置超时以及注销后的用例。

## 按改动定位源码

| 源码入口                                                                                    | 维护时关注的行为                                                                                           |
|---------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------|
| [ShiroSubjectProvider](src/main/java/io/ddd4j/auth/shiro/subject/ShiroSubjectProvider.java) | 先确认使用了哪个 SecurityManager 和当前线程绑定的 Subject，再查为什么取不到身份。                          |
| [ShiroSubject](src/main/java/io/ddd4j/auth/shiro/subject/ShiroSubject.java)                 | 权限、角色和认证状态通过当前 Shiro 主体读取。涉及按账号查询的重载时，核对输入账号与当前 principal 的关系。 |

## 排查顺序

覆盖当前用户、匿名用户以及另一个账号三个输入。认证成功只能说明当前主体已登录，无法代替对目标资源的授权结论。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                                                                                                      |
|------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 未登录时主体接口返回的默认值 | [ShiroSubjectTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-shiro/src/test/java/io/ddd4j/auth/shiro/subject/ShiroSubjectTest.java) · `defaultsWhenNotLoggedIn` |
| 主体提供器返回 Shiro 实现    | [ShiroSubjectProviderTest](src/test/java/io/ddd4j/auth/shiro/subject/ShiroSubjectProviderTest.java) · `getSubject_shouldReturnShiroSubjectInstance`                                                                           |

## 回归

优先运行 [ShiroSubjectTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-shiro/src/test/java/io/ddd4j/auth/shiro/subject/ShiroSubjectTest.java)、[ShiroSubjectProviderTest](src/test/java/io/ddd4j/auth/shiro/subject/ShiroSubjectProviderTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-auth/ddd4j-auth-shiro -am -Dtest=ShiroSubjectTest,ShiroSubjectProviderTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-auth/ddd4j-auth-shiro -am verify
```
