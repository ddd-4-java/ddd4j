# 商品交易样例测试工具

本模块提供实际 HTTP 传输和响应契约断言。测试调用各框架真实启动的 HTTP 服务，在专用 MySQL 库中验证商品交易和鉴权行为。共享的交易流程与数据库设置见[示例总览](../README.md)。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-testkit -am test
```

## HTTP 请求时限

三条版本线都提供 `io.ddd4j.sample.order.testkit.http` 下的 HttpClient、HttpRequest 和 HttpResponse。
连接时限由 `connectTimeout` 设置。请求的 `timeout` 从执行交换起覆盖连接、读取响应头和正文，默认 20 秒。持续到达的响应数据不会延长时限。同步请求超时抛出 I/O 异常，异步请求以异常完成。
