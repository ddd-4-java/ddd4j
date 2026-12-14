# ddd4j-sample-order-testkit

## 比较七种认证接入时，什么算同一个行为

[SampleContractAssertions.authentication](src/main/java/io/ddd4j/sample/order/testkit/SampleContractAssertions.java)
通过 [AuthSampleDriver](src/main/java/io/ddd4j/sample/order/testkit/AuthSampleDriver.java)
依次做登录、读取身份、授权、拒绝、故意抛错、登出和旧凭据复用，并在每个阶段检查上下文已清理。各样例把这些操作接到自己的后端和请求作用域。这样能比较相同承诺，同时能指出第一个丢失身份或没有恢复现场的阶段。

要观察真实 HTTP
边界时，[SampleHttpTransport.request](src/main/java/io/ddd4j/sample/order/testkit/SampleHttpTransport.java)
发送方法、头和正文，保留原始状态及响应。登录头、服务器启停和数据库归具体宿主配置。该模块提供输入与断言，实际业务状态仍由共享交易链产生。

运输层遇到线程中断时关闭活动连接、恢复中断标志并传出 I/O 错误。鉴权测试按引擎选择 driver，未知或缺失引擎在调用 driver
前拒绝。新增框架驱动时复用同一套请求边界断言。

## 按改动定位源码

| 源码入口                                                                                              | 维护时关注的行为                                                                          |
|-------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------|
| [AuthSampleDriver](src/main/java/io/ddd4j/sample/order/testkit/AuthSampleDriver.java)                 | 从登录、使用凭据访问到退出走完整请求序列。排查失败时保留发生变化的 token 和 HTTP 状态。   |
| [SampleContractAssertions](src/main/java/io/ddd4j/sample/order/testkit/SampleContractAssertions.java) | 共享断言约定各框架对外暴露的一致交易结果。若只有一个框架失败，先看该框架的响应转换。      |
| [SampleHttpTransport](src/main/java/io/ddd4j/sample/order/testkit/SampleHttpTransport.java)           | 客户端请求、头和响应从传输接口进出。接入新示例要核对 transport 实际连接的地址及生命周期。 |

## 排查顺序

修改共享断言会影响所有使用它的示例。先确定差异属于交易契约、认证契约还是单个服务器的启动及路由配置。

## 已有行为用例

| 要核对的行为                          | 对应用例                                                                                                                                                                                     |
|---------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 传输中断转换为 I/O 异常并恢复中断标记 | [SampleHttpTransportInterruptionTest](src/test/java/io/ddd4j/sample/order/testkit/SampleHttpTransportInterruptionTest.java) · `nativePublicTransportConvertsInterruptionToIoAndRestoresFlag` |
| 两种认证名称均覆盖请求边界            | [SampleContractAssertionsTest](src/test/java/io/ddd4j/sample/order/testkit/SampleContractAssertionsTest.java) · `bothAuthNamesExerciseAllRequestBoundaries`                                  |

## 回归

优先运行 [SampleHttpTransportInterruptionTest](src/test/java/io/ddd4j/sample/order/testkit/SampleHttpTransportInterruptionTest.java)、[SampleContractAssertionsTest](src/test/java/io/ddd4j/sample/order/testkit/SampleContractAssertionsTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-samples/ddd4j-sample-order-testkit -am -Dtest=SampleHttpTransportInterruptionTest,SampleContractAssertionsTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-samples/ddd4j-sample-order-testkit -am verify
```
