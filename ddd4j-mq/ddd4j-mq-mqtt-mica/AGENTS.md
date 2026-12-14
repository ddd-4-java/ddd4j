# ddd4j-mq-mqtt-mica

## mica-mqtt 如何接入共享的监听接口

[MicaMqttMQClient.initProducer](src/main/java/io/ddd4j/mq/mqttmica/MicaMqttMQClient.java) 将核心事件编码为 MQTT 载荷，按配置取得
QoS，调用 mica
客户端发布并检查发送结果。[MicaMqttMQClient.initConsumer](src/main/java/io/ddd4j/mq/mqttmica/MicaMqttMQClient.java)
把订阅回调收到的消息和头转换回 [MQEvent](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/event/MQEvent.java)
，再交给监听器。客户端连通、协议订阅成功和业务方法完成是三个需要分别观察的节点。

监听器持有 [MicaMqttAcknowledgment](src/main/java/io/ddd4j/mq/mqttmica/MicaMqttAcknowledgment.java)。`ack`
记录本次处理完成。[MicaMqttAcknowledgment.nack](src/main/java/io/ddd4j/mq/mqttmica/MicaMqttAcknowledgment.java) 对要求
broker 重投的调用抛出异常。要让应用失败后重新处理，应从现有应用投递策略接入，不能把本地标志当作 broker 已安排重投。

订阅需要等原生 AIO 客户端连接就绪。修改 nack 时区分是否要求 requeue：不支持的请求应失败且保留确认机会。协议头兼容性另查稳定
user property 与旧字段的读取顺序。

## 按改动定位源码

| 源码入口                                                                                 | 维护时关注的行为                                                                                                                  |
|------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| [MicaMqttMQClient](src/main/java/io/ddd4j/mq/mqttmica/MicaMqttMQClient.java)             | 启动时先追踪连接就绪，再看注册的消费订阅。遇到首条消息丢失时检查连接回调与订阅的顺序。                                            |
| [MicaMqttAcknowledgment](src/main/java/io/ddd4j/mq/mqttmica/MicaMqttAcknowledgment.java) | mica-mqtt 自身处理协议级 PUBACK，此适配器记录应用端的已处理状态。核对拒绝或重试的返回语义，不能从本地标记推断 broker 已重新交付。 |

## 排查顺序

保留 broker 提供的 QoS、标志位和应用可见的头字段。连接就绪问题与帧到消息的映射问题可以独立定位。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                                                                                                                      |
|----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 等待原生连接就绪后才订阅         | [MicaMqttConnectionReadinessTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-mqtt-mica/src/test/java/io/ddd4j/mq/mqttmica/MicaMqttConnectionReadinessTest.java) · `waitsForNativeClientConnectionBeforeSubscription` |
| 不支持重新入队时保留本次确认机会 | [MicaMqttAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/mqttmica/MicaMqttAcknowledgmentContractTest.java) · `requeueRequestsFailWithoutClaimingAcknowledgment`                                                                                                         |

## 回归

优先运行 [MicaMqttConnectionReadinessTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-mqtt-mica/src/test/java/io/ddd4j/mq/mqttmica/MicaMqttConnectionReadinessTest.java)、[MicaMqttAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/mqttmica/MicaMqttAcknowledgmentContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-mqtt-mica -am -Dtest=MicaMqttConnectionReadinessTest,MicaMqttAcknowledgmentContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-mqtt-mica -am verify
```
