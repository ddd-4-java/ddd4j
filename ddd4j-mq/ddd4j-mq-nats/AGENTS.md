# ddd4j-mq-nats

## JetStream 要求决定可用的交付语义

[NatsMQClient.initProducer](src/main/java/io/ddd4j/mq/nats/NatsMQClient.java) 优先通过 JetStream 发布。配置要求 JetStream
时，发布或订阅失败会向上报告。允许降级时才使用 Core
NATS。[NatsMQClient.initConsumer](src/main/java/io/ddd4j/mq/nats/NatsMQClient.java) 同样先尝试带 durable
身份的订阅，再按配置决定是否允许回退。部署者对持久交付的要求必须同时约束这两个入口。

收到消息后调用 [NatsMQClient.onMessage](src/main/java/io/ddd4j/mq/nats/NatsMQClient.java)
，按交付类型及标记进入 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)。[NatsAcknowledgment](src/main/java/io/ddd4j/mq/nats/NatsAcknowledgment.java)
的 `ack` 和 `nak` 表达 JetStream 消息的确认行为。排查订阅恢复或未重投，先记录实际建立的订阅模式、subject 与 durable 名称。

把需要重投的 nack 映射为 JetStream 的 nak。调整 correlation 或消息标识时分别检查发布的原生 header 和消费侧优先读取的字段。用
JetStream 验证真正收到发布确认。

## 按改动定位源码

| 源码入口                                                                     | 维护时关注的行为                                                                         |
|------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [NatsMQClient](src/main/java/io/ddd4j/mq/nats/NatsMQClient.java)             | 发布时查 JetStream 回执，消费时查原生 header 和因果信息恢复。关闭时跟踪 drain 是否完成。 |
| [NatsAcknowledgment](src/main/java/io/ddd4j/mq/nats/NatsAcknowledgment.java) | 从消费结果追到 JetStream 的确认和重新交付动作，用同一条消息观察失败后的行为。            |

## 排查顺序

定位发布超时、消费重投或关闭期间丢失时，分别记录发布回执、consumer 确认状态及连接 drain 的结果。

## 已有行为用例

| 要核对的行为                        | 对应用例                                                                                                                                                                                                                                                            |
|-------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 持久发布失败时阻止回退为非持久发送  | [NatsAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/nats/NatsAcknowledgmentContractTest.java) · `shouldFailInsteadOfFallingBackToNonDurableCorePublish`                                                                                                      |
| 按配置建连并取得 JetStream 发布确认 | [NatsJetStreamIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-nats/src/test/java/io/ddd4j/mq/nats/NatsJetStreamIntegrationTest.java) · `natsPropertiesConnectsAndJetStreamAcknowledgesPublish` |

## 回归

优先运行 [NatsAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/nats/NatsAcknowledgmentContractTest.java)、[NatsJetStreamIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-nats/src/test/java/io/ddd4j/mq/nats/NatsJetStreamIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-nats -am -Dtest=NatsAcknowledgmentContractTest,NatsJetStreamIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-nats -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
