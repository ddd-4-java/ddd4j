# ddd4j-mq-rabbitmq

## 生产确认与消费确认使用不同的 AMQP 操作

[RabbitMQClient.initProducer](src/main/java/io/ddd4j/mq/rabbitmq/RabbitMQClient.java) 以 mandatory 方式 `basicPublish`
。开启 publisher confirm 后，发布通道进入 confirm 模式并等待 `waitForConfirmsOrDie`。发送结果涉及路由返回和 broker
确认。它无法给出另一端业务处理的结果。

接收侧 [RabbitMQClient.initConsumer](src/main/java/io/ddd4j/mq/rabbitmq/RabbitMQClient.java) 从交付拿到 channel 和
delivery
tag，把确认句柄交给 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)。[RabbitAcknowledgment.ack](src/main/java/io/ddd4j/mq/rabbitmq/RabbitAcknowledgment.java)、
`nack`、`reject` 在这个 channel 上操作同一个 tag。批量和重新入队标志直接影响 broker 的处置范围。跨通道传递 tag 或用业务消息
ID 代替 tag 都破坏这层对应关系。

发布端的持久化属性与 broker confirm 是两个独立步骤。改成功返回时机时检查是否已等待 confirm。消费失败要求重投时核对 native
nack 的 requeue 参数。

## 按改动定位源码

| 源码入口                                                                             | 维护时关注的行为                                                                                  |
|--------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------|
| [RabbitMQClient](src/main/java/io/ddd4j/mq/rabbitmq/RabbitMQClient.java)             | 从生产 channel 上的发布确认追到消费 channel 的交付。消息持久化设置与 publisher confirm 各自检查。 |
| [RabbitAcknowledgment](src/main/java/io/ddd4j/mq/rabbitmq/RabbitAcknowledgment.java) | 消费确认使用所属 channel 的 delivery tag。重投异常时核对 nack 是否指定重新入队。                  |

## 排查顺序

先确认失败发生在 broker 接收之前还是消费之后。两个方向的确认使用不同原生操作，不能以一方成功推断另一方。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                               |
|--------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 持久消息发布并等待 broker 确认 | [RabbitMQAdapterContractTest](src/test/java/io/ddd4j/mq/rabbitmq/RabbitMQAdapterContractTest.java) · `shouldPublishPersistentMessageAndWaitForBrokerConfirm`           |
| 监听失败触发负确认与重新交付   | [RabbitMQContainerIntegrationTest](src/test/java/io/ddd4j/mq/rabbitmq/RabbitMQContainerIntegrationTest.java) · `failedListenerShouldBeNackedAndRedeliveredByTheBroker` |

## 回归

优先运行 [RabbitMQAdapterContractTest](src/test/java/io/ddd4j/mq/rabbitmq/RabbitMQAdapterContractTest.java)、[RabbitMQContainerIntegrationTest](src/test/java/io/ddd4j/mq/rabbitmq/RabbitMQContainerIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-rabbitmq -am -Dtest=RabbitMQAdapterContractTest,RabbitMQContainerIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-rabbitmq -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
