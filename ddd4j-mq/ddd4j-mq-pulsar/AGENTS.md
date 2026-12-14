# ddd4j-mq-pulsar

## 订阅确认为什么需要原生 Consumer 与 Message

[PulsarMQClient.initConsumer](src/main/java/io/ddd4j/mq/pulsar/PulsarMQClient.java) 将 Pulsar
消息交给 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java) 分派，并把同次交付的 consumer 与
message
交给 [PulsarAcknowledgment](src/main/java/io/ddd4j/mq/pulsar/PulsarAcknowledgment.java)。[PulsarAcknowledgment.ack](src/main/java/io/ddd4j/mq/pulsar/PulsarAcknowledgment.java)
可确认单条消息，批量参数会走累计确认。负确认调用 `negativeAcknowledge`，会触发重投，故 `nack(false)` 明确拒绝这种参数组合。

消息可按业务键发送，订阅位置则受订阅名称和确认方式影响。修改路由时跟踪 [PulsarMQClient.initProducer](src/main/java/io/ddd4j/mq/pulsar/PulsarMQClient.java)
生成的消息，修改重投时核对订阅模式与原生消息 ID。TDMQ 的原生模式也沿用这里的客户端。

分区策略决定原生消息的 key。改重投时同时检查监听失败和显式不要求重排队两条路径。容器测试从实际订阅端核对带 tag 消息和因果属性。

## 按改动定位源码

| 源码入口                                                                           | 维护时关注的行为                                                                      |
|------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| [PulsarMQClient](src/main/java/io/ddd4j/mq/pulsar/PulsarMQClient.java)             | 从发送端分区键和消息属性追到 consumer 收到的原始消息。查顺序问题时保留 topic 和 key。 |
| [PulsarAcknowledgment](src/main/java/io/ddd4j/mq/pulsar/PulsarAcknowledgment.java) | 确认和负确认使用实际收到的消息。追查重投时同时核对订阅身份和当前消息标识。            |

## 排查顺序

区分 producer 写入成功、订阅接收及消费者确认三个阶段。排查资源问题还应记录 producer、consumer 和原生 client 的所有者。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                                                                                                                        |
|--------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 配置的路由策略如何选择分区键   | [PulsarPartitionKeyContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-pulsar/src/test/java/io/ddd4j/mq/pulsar/PulsarPartitionKeyContractTest.java) · `routesByConfiguredStrategy`                |
| 监听失败后原生 broker 重新交付 | [PulsarContainerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-pulsar/src/test/java/io/ddd4j/mq/pulsar/PulsarContainerIntegrationTest.java) · `failedListenerIsRedeliveredByNativeBroker` |

## 回归

优先运行 [PulsarPartitionKeyContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-pulsar/src/test/java/io/ddd4j/mq/pulsar/PulsarPartitionKeyContractTest.java)、[PulsarContainerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-pulsar/src/test/java/io/ddd4j/mq/pulsar/PulsarContainerIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-pulsar -am -Dtest=PulsarPartitionKeyContractTest,PulsarContainerIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-pulsar -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
