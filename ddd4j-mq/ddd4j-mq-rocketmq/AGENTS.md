# ddd4j-mq-rocketmq

## 一批 RocketMQ 消息怎样产生消费状态

[RocketMQClient.initConsumer](src/main/java/io/ddd4j/mq/rocketmq/RocketMQClient.java) 将 PushConsumer
的原生批次逐条交给 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)
调用业务监听器。[RocketAcknowledgment.shouldReconsume](src/main/java/io/ddd4j/mq/rocketmq/RocketAcknowledgment.java)
把单条处理时提出的重投要求带回消费回调，再由回调向 broker 返回相应的消费状态。这是批次回调的协议边界，应用应能处理先前已完成的业务消息再次出现。

发送侧 [RocketMQClient.initProducer](src/main/java/io/ddd4j/mq/rocketmq/RocketMQClient.java) 按 topic、tag 和消息键构造原生消息。筛选按
broker 订阅表达式定位，去重按业务消息身份定位。修改表达式不能解决同一消费组中的重复处理。

发送失败要传给 publisher。消费失败要求重投时映射成 broker 的重新消费动作。用带 namespace、tag 的消息验证原生 header
能到达消费端，并覆盖失败后再次交付。

## 按改动定位源码

| 源码入口                                                                             | 维护时关注的行为                                                                        |
|--------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------|
| [RocketMQClient](src/main/java/io/ddd4j/mq/rocketmq/RocketMQClient.java)             | 生产端路由键、topic、tag 及消费端消息属性在此衔接。追踪一次失败交付时保留原生消息身份。 |
| [RocketAcknowledgment](src/main/java/io/ddd4j/mq/rocketmq/RocketAcknowledgment.java) | 从消费结果追到是否重新消费，核对异常和显式失败是不是触发了预期的 broker 动作。          |

## 排查顺序

诊断同名 topic 收不到消息时应同时记录 namespace 与订阅过滤条件。确认选中正确消息后，再处理载荷解码。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                                                                                                                          |
|--------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 负确认向 broker 请求重新消费   | [RocketAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/rocketmq/RocketAcknowledgmentContractTest.java) · `shouldRequestBrokerReconsumeOnNack`                                                                                                               |
| 监听失败后原生 broker 重新交付 | [RocketMQNativeIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-rocketmq/src/test/java/io/ddd4j/mq/rocketmq/RocketMQNativeIntegrationTest.java) · `failedListenerIsRedeliveredByNativeBroker` |

## 回归

优先运行 [RocketAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/rocketmq/RocketAcknowledgmentContractTest.java)、[RocketMQNativeIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-rocketmq/src/test/java/io/ddd4j/mq/rocketmq/RocketMQNativeIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-rocketmq -am -Dtest=RocketAcknowledgmentContractTest,RocketMQNativeIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-rocketmq -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
