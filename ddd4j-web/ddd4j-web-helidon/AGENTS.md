# ddd4j-web-helidon

## Jersey 资源返回前后如何共享一次会话

[Ddd4jHelidonRequestFilter.filter](src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonRequestFilter.java)
解析原生请求，为认证、租户和幂等建立 [SynchronousWebRequestSession](../ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/SynchronousWebRequestSession.java)
，把会话保存在 JAX-RS
请求属性。资源抛出的异常由 [Ddd4jHelidonExceptionMapper.toResponse](src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonExceptionMapper.java)
转换为可返回的状态和错误体。

[Ddd4jHelidonResponseFilter.filter](src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonResponseFilter.java) 从同一请求属性取出会话，写回
request ID 与 trace ID，按最终状态是否小于 400 完成会话，再移除属性。Helidon 的 CDI 扩展管理进程级服务，这里的两个过滤器管理单次请求，二者的启停时机不同。

公开路径从配置进入 JAX-RS 请求过滤器，解析时保留对条目周围空白的处理。调整异常映射器时通过 HTTP 契约检查实际状态和正文，直接调用
mapper 无法发现注册缺失。

## 按改动定位源码

| 源码入口                                                                                           | 维护时关注的行为                                                                   |
|----------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| [Ddd4jHelidonRequestFilter](src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonRequestFilter.java)     | 从 Jersey 请求过滤器追到是否中止请求及已保存的请求状态。                           |
| [Ddd4jHelidonResponseFilter](src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonResponseFilter.java)   | 正常响应和提前结束都需要检查响应头与上下文释放，尤其是请求过滤器已设置部分状态时。 |
| [Ddd4jHelidonExceptionMapper](src/main/java/io/ddd4j/web/helidon/Ddd4jHelidonExceptionMapper.java) | 资源方法抛出异常后，从 JAX-RS 映射器追到最终状态和错误体。                         |

## 排查顺序

定位错误响应时记录请求过滤器、资源方法、异常映射器和响应过滤器中实际进入的环节，再检查重复写响应或遗漏清理。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                                                                                                                                                              |
|------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 公共路径配置去除条目两端空白 | [Ddd4jHelidonWebConfigurationContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-helidon/src/test/java/io/ddd4j/web/helidon/Ddd4jHelidonWebConfigurationContractTest.java) · `publicPathsTrimWhitespaceAroundEntries` |
| 请求首选语言的解析           | [Ddd4jHelidonWebContractTest](src/test/java/io/ddd4j/web/helidon/Ddd4jHelidonWebContractTest.java) · `resolvesPreferredRequestLanguage`                                                                                                                                               |

## 回归

优先运行 [Ddd4jHelidonWebConfigurationContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-helidon/src/test/java/io/ddd4j/web/helidon/Ddd4jHelidonWebConfigurationContractTest.java)、[Ddd4jHelidonWebContractTest](src/test/java/io/ddd4j/web/helidon/Ddd4jHelidonWebContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-helidon -am -Dtest=Ddd4jHelidonWebConfigurationContractTest,Ddd4jHelidonWebContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-helidon -am verify
```
