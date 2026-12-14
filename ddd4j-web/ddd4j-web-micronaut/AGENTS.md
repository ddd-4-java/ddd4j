# ddd4j-web-micronaut

## 跨订阅传播的请求状态

[Ddd4jMicronautWebFilter.filter](src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautWebFilter.java) 收到 Micronaut 的
continuation 与 `MutablePropagatedContext`
，将请求、主体作为 [Ddd4jMicronautContext](src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautContext.java) 传播给下游，再调用
`continuation.proceed()`。这个上下文在进入和退出工作线程时有对应的更新和恢复动作，适用于控制器返回 Publisher 后才执行的业务。

响应、异常和取消分别由 `doOnNext`、`doOnError`、`doOnCancel`
处理幂等占用与观测状态。错误体再经 [Ddd4jMicronautExceptionHandler](src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautExceptionHandler.java)
翻译。修改清理逻辑应同时追踪未产生响应就取消的订阅。

HTTP 上下文同时承载请求与主体。改远端地址来源时使用 Micronaut 请求对象校验。改异常翻译时检查实际返回的状态与响应体。上下文构造应及早拒绝缺失的
request 或 subject。

## 按改动定位源码

| 源码入口                                                                                                   | 维护时关注的行为                                                                                |
|------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------|
| [Ddd4jMicronautWebFilter](src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautWebFilter.java)               | 从 Micronaut 过滤器追到放行、拒绝及响应路径。核对短路响应中哪些头已经写入。                     |
| [Ddd4jMicronautContext](src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautContext.java)                   | 跨执行线程时查看 updateThreadContext 和 restoreThreadContext 的配对，检查原线程已有值能否恢复。 |
| [Ddd4jMicronautExceptionHandler](src/main/java/io/ddd4j/web/micronaut/Ddd4jMicronautExceptionHandler.java) | 错误体的最终状态来自原生异常处理器。核对异常映射和过滤器已写入的请求信息。                      |

## 排查顺序

查租户或主体串请求时保留调用前、切换线程后及请求结束三个时点的值。

## 已有行为用例

| 要核对的行为             | 对应用例                                                                                                                                                                                                                                                                        |
|--------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 缺少远端地址时的回退值   | [Ddd4jMicronautRemoteAddressContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-micronaut/src/test/java/io/ddd4j/web/micronaut/Ddd4jMicronautRemoteAddressContractTest.java) · `absentRemoteAddressUsesUnknown` |
| 未授权异常转换为对外响应 | [Ddd4jMicronautExceptionHandlerTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-micronaut/src/test/java/io/ddd4j/web/micronaut/Ddd4jMicronautExceptionHandlerTest.java) · `handleTranslatesUnauthorized`             |

## 回归

优先运行 [Ddd4jMicronautRemoteAddressContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-micronaut/src/test/java/io/ddd4j/web/micronaut/Ddd4jMicronautRemoteAddressContractTest.java)、[Ddd4jMicronautExceptionHandlerTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-micronaut/src/test/java/io/ddd4j/web/micronaut/Ddd4jMicronautExceptionHandlerTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-micronaut -am -Dtest=Ddd4jMicronautRemoteAddressContractTest,Ddd4jMicronautExceptionHandlerTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-micronaut -am verify
```
