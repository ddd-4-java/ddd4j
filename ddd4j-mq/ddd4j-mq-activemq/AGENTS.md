# ddd4j-mq-activemq

## JMS 的确认落在原始消息和会话上

[ActiveMQClient.initConsumer](src/main/java/io/ddd4j/mq/activemq/ActiveMQClient.java) 建立 JMS
消费者，把收到的原生消息、会话和消息标识带入 [ActiveMQAcknowledgment](src/main/java/io/ddd4j/mq/activemq/ActiveMQAcknowledgment.java)
，再进入 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)
的监听分派。[ActiveMQAcknowledgment.ack](src/main/java/io/ddd4j/mq/activemq/ActiveMQAcknowledgment.java) 调用
`Message.acknowledge`。要求重投的 nack 调用 `Session.recover`，不重投时则确认消息。因此 recover 的作用范围要结合源会话的确认模式理解。

发送和订阅使用的目的地、持久订阅身份与业务事件的 ID 各有用途。改订阅重建时跟踪 JMS 使用的客户端与订阅名。改消费去重时跟踪业务消息标识。Session
句柄只在该次原生交付的生命周期内有意义。

客户端工厂设置 clientId 时只取一次配置前缀。改 JMS 映射时从消费消息的原生 properties 核对因果头。用 Artemis 容器触发一次
handler 失败，观察重新投递。

## 按改动定位源码

| 源码入口                                                                                 | 维护时关注的行为                                                                           |
|------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------|
| [ActiveMQClient](src/main/java/io/ddd4j/mq/activemq/ActiveMQClient.java)                 | 从创建连接、设置客户端标识追到会话和监听器。排查持久订阅时保留 broker 端识别到的订阅身份。 |
| [ActiveMQAcknowledgment](src/main/java/io/ddd4j/mq/activemq/ActiveMQAcknowledgment.java) | 先确认会话的事务和确认模式，再判断成功与失败分别落到哪种 JMS 操作。                        |

## 排查顺序

核对重投时使用同一条消息的 JMS 属性及消费结果。连接成功不能证明会话恢复后的消息处理正确。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                                                                                                                                            |
|------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 设置工厂客户端标识时读取前缀的时机 | [ActiveMQClientIdConfigurationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-activemq/src/test/java/io/ddd4j/mq/activemq/ActiveMQClientIdConfigurationTest.java) · `readsClientIdPrefixOnceWhenSettingFactoryClientId`   |
| 处理失败后重投并保留消息标识       | [ArtemisContainerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-activemq/src/test/java/io/ddd4j/mq/activemq/ArtemisContainerIntegrationTest.java) · `failedHandlerIsRedeliveredAndPublishedMessageKeepsItsId` |

## 回归

优先运行 [ActiveMQClientIdConfigurationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-activemq/src/test/java/io/ddd4j/mq/activemq/ActiveMQClientIdConfigurationTest.java)、[ArtemisContainerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-activemq/src/test/java/io/ddd4j/mq/activemq/ArtemisContainerIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-activemq -am -Dtest=ActiveMQClientIdConfigurationTest,ArtemisContainerIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-activemq -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
