# ddd4j-web-webflux

## Reactor Context 如何跨线程保留主体

[Ddd4jWebFluxFilter.filter](src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxFilter.java)
建立请求执行链，[Ddd4jWebFluxFilter.invoke](src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxFilter.java) 用 `contextWrite`
放入请求与可选主体。响应式业务从 [Ddd4jWebFluxContext.currentRequest](src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxContext.java)
等入口在订阅上下文读取。需要调用同步组件时，其作用域应限制在被桥接的那次调用内。

幂等获取有自己的调度及取消逻辑，过滤链最终通过 `doFinally`
收尾。请求在异步获取期间取消、业务执行失败、成功写出响应，决定的是不同的占用结果。调整链顺序时须看订阅发生在哪里，以及哪个回调实际观察到结束信号。

```mermaid
flowchart TD
  A["WebFilter 创建响应链"] --> B["订阅时处理请求和幂等占用"]
  B --> C["contextWrite 传播请求和可选主体"]
  C --> D["下游 Handler"]
  D --> E["成功、异常或取消"]
  E --> F["按终止结果处理占用并清理"]
```

请求信息经 Reactor Context 传播。解析 API 版本时 header 优先、缺少 header 才看路径，并放入 exchange
属性。关闭可选追踪时，公开请求仍要可用，业务异常仍按原状态返回。

## 按改动定位源码

| 源码入口                                                                                                                                                                                         | 维护时关注的行为                                                                   |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| [Ddd4jWebFluxFilter](src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxFilter.java)                                                                                                                 | 沿过滤链追到响应提交、错误与取消。上下文恢复和资源释放要按订阅生命周期检查。       |
| [Ddd4jWebFluxContext](src/main/java/io/ddd4j/web/webflux/Ddd4jWebFluxContext.java)                                                                                                               | 需要跨异步边界传递的请求值，从响应式上下文追到消费端。避免仅凭当前线程上的值判断。 |
| [ApiVersionWebFilter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webflux/src/main/java/io/ddd4j/web/webflux/ApiVersionWebFilter.java) | 版本解析在过滤链中发生。检查变更后下游订阅者是否仍能读到选定版本。                 |

## 排查顺序

记录过滤器链实际返回的 Publisher，并区分订阅前、信号传递期间与终止后读取上下文的结果。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                                                                                                    |
|----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 两种版本来源都缺失时选择默认版本 | [ApiVersionWebFilterTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webflux/src/test/java/io/ddd4j/web/webflux/ApiVersionWebFilterTest.java) · `filterFallsBackToDefaultVersionWhenBothMissing` |
| 请求首选语言的解析               | [Ddd4jWebFluxHttpContractTest](src/test/java/io/ddd4j/web/webflux/Ddd4jWebFluxHttpContractTest.java) · `resolvesPreferredRequestLanguage`                                                                                                                   |

## 回归

优先运行 [ApiVersionWebFilterTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webflux/src/test/java/io/ddd4j/web/webflux/ApiVersionWebFilterTest.java)、[Ddd4jWebFluxHttpContractTest](src/test/java/io/ddd4j/web/webflux/Ddd4jWebFluxHttpContractTest.java)、[Ddd4jWebFluxOptionalTracingTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webflux/src/test/java/io/ddd4j/web/webflux/Ddd4jWebFluxOptionalTracingTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-webflux -am -Dtest=ApiVersionWebFilterTest,Ddd4jWebFluxHttpContractTest,Ddd4jWebFluxOptionalTracingTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-webflux -am verify
```
