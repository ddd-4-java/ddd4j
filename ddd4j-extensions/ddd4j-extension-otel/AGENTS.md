# ddd4j-extension-otel

## 从已有业务回调生成可观测数据

核心 MQ 的 [MQOutboxDispatcher](../../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java)
决定一条记录已发布、应重试还是已终止，再通知 [OtelMQDeliveryObserver](src/main/java/io/ddd4j/extension/otel/OtelMQDeliveryObserver.java)
。收件箱处理也通过同一观察接口报告已处理或重复。该模块把已经发生的状态转换翻译成遥测信号。应从投递状态机确定事件含义，再决定埋点，避免一次重试被记为一次新的业务成功。

[AuthSpan](src/main/java/io/ddd4j/extension/otel/AuthSpan.java)
包裹主体操作，[Ddd4jOtel.enrichWithBusinessContext](src/main/java/io/ddd4j/extension/otel/Ddd4jOtel.java)
从当前上下文补齐业务属性。投影批次度量另有 [OpenTelemetryProjectionMetrics](../../ddd4j-metrics/src/main/java/io/ddd4j/metrics/OpenTelemetryProjectionMetrics.java)
消费投影回调。改链路属性时先找到产生业务结果的那条回调，避免从日志倒推业务结果。

装饰业务操作时必须返回被包装 supplier 或权限 provider 的结果。缓存未命中仍执行 supplier，权限拒绝必须原样传出。用 no-op
OTel 验证业务，再用启用追踪的消费方核对 span。

实现入口见 [AuthSpan](src/main/java/io/ddd4j/extension/otel/AuthSpan.java)、[CacheSpan](src/main/java/io/ddd4j/extension/otel/CacheSpan.java)、[DataScopeSpan](src/main/java/io/ddd4j/extension/otel/DataScopeSpan.java)。

## 按改动定位源码

| 源码入口                                                                                    | 维护时关注的行为                                                               |
|---------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| [Ddd4jOtel](src/main/java/io/ddd4j/extension/otel/Ddd4jOtel.java)                           | 先定位遥测入口获取的组件及上下文，再追到实际创建的 span 或 metric。            |
| [MqSpan](src/main/java/io/ddd4j/extension/otel/MqSpan.java)                                 | MQ 的生产和消费跨越进程。排查 trace 断链需同时看发送端注入和接收端提取的载体。 |
| [OtelMQDeliveryObserver](src/main/java/io/ddd4j/extension/otel/OtelMQDeliveryObserver.java) | 可靠投递通知进入观测层时，按交付结果核对触发的指标和属性。                     |

## 排查顺序

区分 span 的父子关系、终止状态和指标计数。修改传播时，保留已有父上下文和完全没有父上下文两个输入。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                            |
|--------------------------------|-------------------------------------------------------------------------------------------------------------------------------------|
| 追踪包装后的异常仍向调用方传播 | [CacheSpanTest](src/test/java/io/ddd4j/extension/otel/CacheSpanTest.java) · `instrument_throwingException_shouldPropagateException` |
| 观测包装能向调用方传播求值异常 | [DataScopeSpanTest](src/test/java/io/ddd4j/extension/otel/DataScopeSpanTest.java) · `evaluate_propagateException`                   |

## 回归

优先运行 [CacheSpanTest](src/test/java/io/ddd4j/extension/otel/CacheSpanTest.java)、[DataScopeSpanTest](src/test/java/io/ddd4j/extension/otel/DataScopeSpanTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-extensions/ddd4j-extension-otel -am -Dtest=CacheSpanTest,DataScopeSpanTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-extensions/ddd4j-extension-otel -am verify
```
