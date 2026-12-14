# ddd4j-auth-spring

## 从 Spring Bean 初始化到核心主体门面

Sa-Token 和 Shiro 后端可以在各种容器中使用。Spring 工程还需要把它选中的主体提供器交给 Core，并在 MVC 分派时把后端的认证异常映射为
HTTP 响应。这两项 Spring 专属协作由这个模块负责。

[AuthSpringConfiguration.subjectRegistrar](src/main/java/io/ddd4j/auth/spring/AuthSpringConfiguration.java) 暴露 Bean
后处理器，[SubjectRegistrar.postProcessAfterInitialization](src/main/java/io/ddd4j/auth/spring/SubjectRegistrar.java)
识别已初始化的 SubjectProvider
并调用 [SubjectKit.register](../../ddd4j-core/src/main/java/io/ddd4j/core/util/SubjectKit.java)。若容器中同时生成多个
provider，应核对实际经过处理器的实例和注册结果。收到具体请求后，主体门面仍会优先使用请求绑定值。

[SaTokenExceptionHandler](src/main/java/io/ddd4j/auth/spring/satoken/SaTokenExceptionHandler.java)
与 [ShiroExceptionHandler](src/main/java/io/ddd4j/auth/spring/shiro/ShiroExceptionHandler.java)
处理各自后端抛出的异常。处理“未登录却返回权限不足”时从原始异常类型追到 MVC 选中的处理器。令牌验证和权限数据应回到对应后端排查。

主体注册和 MVC 异常分派分别维护。改鉴权返回时验证认证失败与授权失败的差异。已有异常消息应保留，缺失消息时才采用默认原因。用
Spring 的真实分派路径测试处理器选择。

## 按改动定位源码

| 源码入口                                                                                           | 维护时关注的行为                                                                            |
|----------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------|
| [AuthSpringConfiguration](src/main/java/io/ddd4j/auth/spring/AuthSpringConfiguration.java)         | 装配异常时先检查配置生效条件、实际可见的后端以及容器最终选择的 Bean。                       |
| [SubjectRegistrar](src/main/java/io/ddd4j/auth/spring/SubjectRegistrar.java)                       | 跟踪 Bean 初始化后主体提供器如何注册，尤其是容器重复启动及关闭时使用的对象。                |
| [SaTokenExceptionHandler](src/main/java/io/ddd4j/auth/spring/satoken/SaTokenExceptionHandler.java) | 从后端实际抛出的异常类型跟到 HTTP 响应。Shiro 请求则从同模块的 ShiroExceptionHandler 核对。 |

## 排查顺序

遇到错误的 401 或 403，先分清认证失败、权限不足与异常处理器选择错误，再改相应一层。

## 已有行为用例

| 要核对的行为                            | 对应用例                                                                                                                                                                                                                                                                                                  |
|-----------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 初始化后注册实际主体提供器              | [SubjectRegistrarTest](src/test/java/io/ddd4j/auth/spring/SubjectRegistrarTest.java) · `shouldRegisterSubjectProviderAfterInitialization`                                                                                                                                                                 |
| Spring 分派认证失败时使用显式或默认消息 | [SaTokenExceptionDispatchContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-spring/src/test/java/io/ddd4j/auth/spring/SaTokenExceptionDispatchContractTest.java) · `springDispatchesAuthenticationFailureWithExplicitOrDefaultMessage` |

## 回归

优先运行 [SubjectRegistrarTest](src/test/java/io/ddd4j/auth/spring/SubjectRegistrarTest.java)、[SaTokenExceptionDispatchContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-auth/ddd4j-auth-spring/src/test/java/io/ddd4j/auth/spring/SaTokenExceptionDispatchContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-auth/ddd4j-auth-spring -am -Dtest=SubjectRegistrarTest,SaTokenExceptionDispatchContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-auth/ddd4j-auth-spring -am verify
```
