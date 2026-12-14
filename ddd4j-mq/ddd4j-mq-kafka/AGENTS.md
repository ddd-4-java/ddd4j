# ddd4j-mq-kafka

## 消费位置属于 topic、partition 和 group

[KafkaMQClient.initConsumer](src/main/java/io/ddd4j/mq/kafka/KafkaMQClient.java)
建立消费者并将拉取的记录交给 [KafkaMQClient.handleRecord](src/main/java/io/ddd4j/mq/kafka/KafkaMQClient.java)
。分派使用 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)。[KafkaMessageAcknowledgment.ack](src/main/java/io/ddd4j/mq/kafka/KafkaMessageAcknowledgment.java)
为记录所属分区提交下一条 offset。需要重新处理时，`recover(true)` 将位置移回当前记录。业务消息的 ID 可以不变，Kafka
的恢复动作始终定位到具体分区与 offset。

生产侧 [KafkaMQClient.initProducer](src/main/java/io/ddd4j/mq/kafka/KafkaMQClient.java) 把核心事件转换为 Kafka
记录。生产回执和消费组的 offset 是不同方向的进度。排查重复交付时，应把消费者所属组、分区、记录 offset 与业务去重键一起保留。

消费确认的完成点是 offset 提交成功。提交失败后要允许重试，并按消费路径恢复读取位置。显式 listener group 与默认前缀分别测试。注入的
producer 由创建者管理，关闭客户端不能顺带关闭它。

## 按改动定位源码

| 源码入口                                                                                      | 维护时关注的行为                                                                                        |
|-----------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| [KafkaMQClient](src/main/java/io/ddd4j/mq/kafka/KafkaMQClient.java)                           | 对照发送时选出的分区键和消费批次中的 topic、partition、offset。处理失败时还要检查批次内后续记录的位置。 |
| [KafkaMessageAcknowledgment](src/main/java/io/ddd4j/mq/kafka/KafkaMessageAcknowledgment.java) | 从成功或重试路径追到 offset 提交。提交失败后检查消费位置与下一次交付，避免直接跳过失败记录。            |

## 排查顺序

批次定位要保留每个分区的最后成功位置。关闭行为则应区分客户端自己创建的 producer 与调用方注入的 producer。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                    |
|--------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 一条记录失败后仍逐分区按序处理 | [KafkaConsumerBatchRetryTest](src/test/java/io/ddd4j/mq/kafka/KafkaConsumerBatchRetryTest.java) · `shouldProcessEveryPartitionInOrderAfterOneRecordFails`   |
| 提交失败后仍可重试确认         | [KafkaAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/kafka/KafkaAcknowledgmentContractTest.java) · `failedCommitMustLeaveAcknowledgmentOpenForRetry` |

## 回归

优先运行 [KafkaAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/kafka/KafkaAcknowledgmentContractTest.java)、[KafkaMQClientDurabilityContractTest](src/test/java/io/ddd4j/mq/kafka/KafkaMQClientDurabilityContractTest.java)、[KafkaMQClientLifecycleContractTest](src/test/java/io/ddd4j/mq/kafka/KafkaMQClientLifecycleContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-kafka -am -Dtest=KafkaAcknowledgmentContractTest,KafkaMQClientDurabilityContractTest,KafkaMQClientLifecycleContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-kafka -am verify
```
