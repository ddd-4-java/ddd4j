# ddd4j-web-core

## 一个请求需要交还哪些状态

协议适配器先从原生请求提取头、路径与方法，再由 [BearerSubjectAuthenticator.authenticateOptional](src/main/java/io/ddd4j/web/core/auth/BearerSubjectAuthenticator.java)
等共享策略决定是否需要主体。同步宿主通过 [SynchronousWebRequestSession.open](src/main/java/io/ddd4j/web/core/context/SynchronousWebRequestSession.java)
建立请求作用域和幂等状态。[SynchronousWebRequestSession.complete](src/main/java/io/ddd4j/web/core/context/SynchronousWebRequestSession.java)
接收最终成功标志，完成或释放本次占用并关闭作用域。[WebContextScope](src/main/java/io/ddd4j/web/core/context/WebContextScope.java)
保存进入前的状态，退出时恢复，使复用线程能服务下一个请求。

例如 Helidon
的 [Ddd4jHelidonResponseFilter.filter](../ddd4j-web-helidon/src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonResponseFilter.java)
将 HTTP 状态转换成成功标志。会话负责完成共享工作。在哪个框架回调可以得到最终状态，由各 Web 适配器回答。响应式宿主还须处理订阅取消和线程切换。

新增认证头格式前先核对 Authorization scheme 的解析。身份策略和已知异常的状态翻译在公共层维护，调用框架负责写 HTTP
响应。改请求对象时验证已捕获的 method、path 和上下文在后续处理中仍可读。

实现入口见 [BearerTokenResolver](src/main/java/io/ddd4j/web/core/auth/BearerTokenResolver.java)、[BearerSubjectAuthenticator](src/main/java/io/ddd4j/web/core/auth/BearerSubjectAuthenticator.java)。

## 按改动定位源码

| 源码入口                                                                                                  | 维护时关注的行为                                                                         |
|-----------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [WebContextScope](src/main/java/io/ddd4j/web/core/context/WebContextScope.java)                           | 从进入请求到退出请求追踪上下文恢复。嵌套作用域或同一线程处理下一次请求时尤其要检查旧值。 |
| [SynchronousWebRequestSession](src/main/java/io/ddd4j/web/core/context/SynchronousWebRequestSession.java) | 对照同步请求各阶段的成功、提前返回和异常出口，核对每个出口是否释放已取得的资源。         |
| [PathWebAccessPolicy](src/main/java/io/ddd4j/web/core/auth/PathWebAccessPolicy.java)                      | 从方法和路径定位访问规则的匹配顺序。出现错误的开放或拒绝访问时保留实际输入路径。         |

## 排查顺序

公共策略会被多个适配器复用。调整状态或响应头时同时核对核心策略的决定，以及接入层是否把决定写回原生响应。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                     |
|--------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 仅接受 Bearer 类型的认证头     | [WebCoreContractTest](src/test/java/io/ddd4j/web/core/WebCoreContractTest.java) · `shouldResolveOnlyBearerAuthorization`                                     |
| 认证返回已验证主体的 principal | [BearerSubjectAuthenticatorTest](src/test/java/io/ddd4j/web/core/auth/BearerSubjectAuthenticatorTest.java) · `authenticateReturnsPrincipalOfVerifiedSubject` |

## 回归

优先运行 [WebCoreContractTest](src/test/java/io/ddd4j/web/core/WebCoreContractTest.java)、[BearerSubjectAuthenticatorTest](src/test/java/io/ddd4j/web/core/auth/BearerSubjectAuthenticatorTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-core -am -Dtest=WebCoreContractTest,BearerSubjectAuthenticatorTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-core -am verify
```
