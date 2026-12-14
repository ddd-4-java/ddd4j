# ddd4j-web-javalin

## Javalin 路由表里的请求生命周期

[Ddd4jJavalinWeb.configure](src/main/java/io/ddd4j/web/javalin/Ddd4jJavalinWeb.java) 向 `JavalinConfig.routes` 注册
before、after、异常处理器和 readiness 路由。业务 handler
执行前，[Ddd4jJavalinWeb.openContext](src/main/java/io/ddd4j/web/javalin/Ddd4jJavalinWeb.java) 建立请求状态。正常返回进入
`completeContext`，抛出异常则由 `handleException` 翻译响应并清理。状态按 Javalin 请求保存，能让不同回调操作同一份幂等占用与作用域。

新增业务端点沿用 Javalin 路由规则即可。改通用前后置行为时也要追提前结束的请求，否则一次认证拒绝可能遗漏清理，或者异常处理和
after 各写一次响应。

原生路由可能改写当前方法。发布请求失败事件要保留入站 HTTP method。改 before/after 或异常处理时沿请求结束回调检查 OTel
scope，确保下一请求不会继承前一请求的上下文。

## 按改动定位源码

| 源码入口                                                                   | 维护时关注的行为                                                                            |
|----------------------------------------------------------------------------|---------------------------------------------------------------------------------------------|
| [Ddd4jJavalinWeb](src/main/java/io/ddd4j/web/javalin/Ddd4jJavalinWeb.java) | 先看 configure 安装的处理器及顺序。区分应用路由未注册与前置处理器已返回。                   |
| [BaseHandler](src/main/java/io/ddd4j/web/javalin/BaseHandler.java)         | 路由代码从这里读取原生请求。参数或响应异常时保留原始 Context 和最终 HTTP 输出。             |
| [WebKit](src/main/java/io/ddd4j/web/javalin/util/WebKit.java)              | 客户端 IP 和 AJAX 标识从 Javalin Context 读取。排查代理后的地址时核对转发头与原始远端地址。 |

## 排查顺序

排查错误的状态码或重复写响应时先定位配置的异常处理器和具体路由。同一请求是否已结束决定后续处理器可做的工作。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                                                                                                                         |
|------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 请求失败时保留稳定的 HTTP 方法维度 | [BaseHandlerFailureEventTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-javalin/src/test/java/io/ddd4j/web/javalin/BaseHandlerFailureEventTest.java) · `publishesRequestFailureWithStableHttpMethod` |
| 请求结束后释放 OTel 作用域         | [Ddd4jJavalinOtelScopeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-javalin/src/test/java/io/ddd4j/web/javalin/Ddd4jJavalinOtelScopeTest.java) · `requestCompletionMustCloseOtelScope`             |

## 回归

优先运行 [BaseHandlerFailureEventTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-javalin/src/test/java/io/ddd4j/web/javalin/BaseHandlerFailureEventTest.java)、[Ddd4jJavalinOtelScopeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-javalin/src/test/java/io/ddd4j/web/javalin/Ddd4jJavalinOtelScopeTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-javalin -am -Dtest=BaseHandlerFailureEventTest,Ddd4jJavalinOtelScopeTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-javalin -am verify
```
