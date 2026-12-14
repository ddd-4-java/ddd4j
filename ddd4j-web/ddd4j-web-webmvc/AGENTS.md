# ddd4j-web-webmvc

## Servlet 拦截器如何完成一次同步请求

[Ddd4jWebMvcInterceptor.preHandle](src/main/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptor.java) 从 Servlet
请求构建上下文，处理主体与幂等占用，将本次状态保存在请求上。[Ddd4jWebMvcInterceptor.afterCompletion](src/main/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptor.java)
可同时观察最终状态与异常，决定如何完成占用并关闭作用域。preHandle 提前终止时，清理由进入该分支的代码负责，不能指望控制器一定执行。

MVC
对数据操作日志的接点是 [WebMvcApiOperationLogRequestContext](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/logs/WebMvcApiOperationLogRequestContext.java)
，切面经 [ApiOperationLogRequestContext](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-logs/src/main/java/io/ddd4j/data/logs/ApiOperationLogRequestContext.java)
取得请求信息。旧查询参数的映射和字段允许范围另由 [LegacyQueryBinder.bind](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/api/LegacyQueryBinder.java)
处理。属于 Servlet 请求转换的行为应留在这一层，避免向聚合仓储传递原生 request。

preHandle 处理版本和上下文，完成阶段处理幂等结果。完成回调失败也需恢复外层请求上下文。版本来源按 header、路径分别测。Servlet
线程复用问题要在前一请求抛错后发起第二个请求。

## 按改动定位源码

| 源码入口                                                                                                                                                                                                             | 维护时关注的行为                                                                                   |
|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|
| [Ddd4jWebMvcInterceptor](src/main/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptor.java)                                                                                                                              | 从 preHandle 的放行或提前返回追到 afterCompletion 清理。排查上下文泄漏要覆盖没有进入控制器的请求。 |
| [ApiVersionWebInterceptor](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/interceptor/ApiVersionWebInterceptor.java) | 核对请求选择的版本、写入上下文的值及后续读取时刻。                                                 |
| [LegacyQueryBinder](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/api/LegacyQueryBinder.java)                       | 查询参数兼容行为在绑定入口核对。保留原始参数列表以区分缺失、重复和显式空值。                       |

## 排查顺序

区分 Servlet 层、拦截器与控制器各自何时拥有响应。已提交响应后的错误和未放行请求需要单独看清理路径。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                                                                                                               |
|----------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 公共请求上下文成对绑定和清理     | [Ddd4jWebMvcInterceptorTest](src/test/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptorTest.java) · `shouldBindAndClearPublicRequestContext`                                                                                                                             |
| 拦截器在版本头和参数都缺失时回退 | [ApiVersionWebInterceptorTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/ApiVersionWebInterceptorTest.java) · `preHandleFallsBackToDefaultVersionWhenBothMissing` |

## 回归

优先运行 [Ddd4jWebMvcInterceptorTest](src/test/java/io/ddd4j/web/webmvc/Ddd4jWebMvcInterceptorTest.java)、[ApiVersionWebInterceptorTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/ApiVersionWebInterceptorTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-webmvc -am -Dtest=Ddd4jWebMvcInterceptorTest,ApiVersionWebInterceptorTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-webmvc -am verify
```
