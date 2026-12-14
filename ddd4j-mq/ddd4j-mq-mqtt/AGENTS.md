# ddd4j-mq-mqtt

## Paho 的协议确认与业务处理之间

[MqttMQClient.initConsumer](src/main/java/io/ddd4j/mq/mqtt/MqttMQClient.java) 安装 Paho 回调，`messageArrived` 收到 topic
和消息后恢复事件并交给 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)。[MqttAcknowledgment.ack](src/main/java/io/ddd4j/mq/mqtt/MqttAcknowledgment.java)
只记录应用端确认，协议层按 MQTT 的 QoS
完成握手。[MqttAcknowledgment.nack](src/main/java/io/ddd4j/mq/mqtt/MqttAcknowledgment.java)
明确拒绝原生负确认。业务失败的替代投递策略需要由调用方设计。

发布侧 [MqttMQClient.initProducer](src/main/java/io/ddd4j/mq/mqtt/MqttMQClient.java) 将消息送到解析后的 topic。调整会话、订阅或
QoS 时，从 Paho 连接和消息回调核对。变更业务重试时，从消息 ID 与保存失败事件的组件核对。

Paho 客户端处理 QoS 消息时，handler 抛错后不能提前确认。用持久会话和 QoS 1 验证重投。不受支持的确认操作失败后仍应允许有效
ack。注入客户端的关闭权归调用方。

## 按改动定位源码

| 源码入口                                                                     | 维护时关注的行为                                                                 |
|------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| [MqttMQClient](src/main/java/io/ddd4j/mq/mqtt/MqttMQClient.java)             | 从 Paho 建连和订阅追到消息抵达回调，分别核对客户端标识、会话设置、topic 和 QoS。 |
| [MqttAcknowledgment](src/main/java/io/ddd4j/mq/mqtt/MqttAcknowledgment.java) | 在手动确认路径对照原生消息标识和 QoS。回调返回与 broker 确认完成应分别观察。     |

## 排查顺序

调查断线恢复时保留断线前使用的 client ID、订阅和会话配置。否则很难区分建立新会话与恢复旧会话。

## 已有行为用例

| 要核对的行为                             | 对应用例                                                                                                                                                                                                                                                                          |
|------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 拒绝不支持的操作后仍可正常确认           | [MqttAdapterContractTest](src/test/java/io/ddd4j/mq/mqtt/MqttAdapterContractTest.java) · `shouldRejectUnsupportedOperationsWithoutAcknowledgingAndAllowAck`                                                                                                                       |
| 收发保留载荷标识，注入客户端由调用方持有 | [MqttContainerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-mqtt/src/test/java/io/ddd4j/mq/mqtt/MqttContainerIntegrationTest.java) · `publishesAndConsumesPayloadIdWithoutTakingOwnershipOfInjectedClient` |

## 回归

优先运行 [MqttAdapterContractTest](src/test/java/io/ddd4j/mq/mqtt/MqttAdapterContractTest.java)、[MqttContainerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-mqtt/src/test/java/io/ddd4j/mq/mqtt/MqttContainerIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-mqtt -am -Dtest=MqttAdapterContractTest,MqttContainerIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-mqtt -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
