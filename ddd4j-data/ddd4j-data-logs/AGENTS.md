# ddd4j-data-logs

## 谁能看到 HTTP 请求，谁能改变异常结果

[ApiOperationLogAspect.aroundMethod](src/main/java/io/ddd4j/data/logs/aspect/ApiOperationLogAspect.java)
围绕业务调用计时，成功时把原始返回值交给 `afterReturing` 并返回。异常时把处理交给 `wrapThrowing`，在该分支结束时调用
`afterThrowing`。最终清理 MDC。日志通知自身的失败由 `invokeSafely` 隔离，异常包装器则参与决定调用者看到的结果，调整这两类回调的影响不同。

切面向 [ApiOperationLogRequestContext](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-logs/src/main/java/io/ddd4j/data/logs/ApiOperationLogRequestContext.java)
读取请求标识、URI 和地址。Servlet
的数据从 [WebMvcApiOperationLogRequestContext](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/logs/WebMvcApiOperationLogRequestContext.java)
进入。日志保存由 [DefaultApiOperationLogProvider](src/main/java/io/ddd4j/data/logs/DefaultApiOperationLogProvider.java)
的扩展点承接。新增 Web 宿主时，提供请求上下文即可复用这套记录流程。

切面需要方法调用信息，URI 和 IP 来自外部提供的请求上下文。改取值顺序时覆盖 Servlet 请求与原生上下文同时存在、以及只有原生上下文两种情况。HTTP
桥接断言放在 web-webmvc，单独构建本 JAR 无法运行它。

## 按改动定位源码

| 源码入口                                                                                                                                                                                                          | 维护时关注的行为                                                             |
|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------|
| [ApiOperationLogAspect](src/main/java/io/ddd4j/data/logs/aspect/ApiOperationLogAspect.java)                                                                                                                       | 从被拦截方法的入参、返回或异常追到日志提供器，区分原业务异常与写日志的失败。 |
| [ApiOperationLogRequestContext](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-logs/src/main/java/io/ddd4j/data/logs/ApiOperationLogRequestContext.java) | 跟踪请求上下文绑定和释放，核对同线程连续两个请求取得的 URI 和来源地址。      |
| [DefaultApiOperationLogProvider](src/main/java/io/ddd4j/data/logs/DefaultApiOperationLogProvider.java)                                                                                                            | 日志内容已经正确但输出异常时，从提供器的接收入口继续定位。                   |

## 排查顺序

需要判断 HTTP 信息来源时，使用 Web MVC 消费模块的桥接用例。缺少 Servlet 请求也要能识别通过原生适配器传入的信息。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                                                                                                                                                    |
|------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 请求参数、请求头及生成标识的优先级 | [ApiOperationLogHttpBridgeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/logs/ApiOperationLogHttpBridgeTest.java) · `legacyRequestContextHolderKeepsParameterThenHeaderThenSnowflake` |

## 回归

优先运行 [ApiOperationLogHttpBridgeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/logs/ApiOperationLogHttpBridgeTest.java)
。这些用例位于 ddd4j-web-webmvc，从仓库根目录选择该模块。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-webmvc -am -Dtest=ApiOperationLogHttpBridgeTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-webmvc -am verify
```
