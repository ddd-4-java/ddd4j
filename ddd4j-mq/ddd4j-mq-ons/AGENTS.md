# ddd4j-mq-ons

## ONS 监听回调怎样通知服务端重投

[OnsMQClient.initConsumer](src/main/java/io/ddd4j/mq/ons/OnsMQClient.java) 把阿里云 ONS
监听器接到 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)，[OnsAcknowledgment](src/main/java/io/ddd4j/mq/ons/OnsAcknowledgment.java)
将成功或要求重试记录为 ONS 的 `Action`。SDK 观察回调最终返回的 `CommitMessage` 或 `ReconsumeLater`，应用不能在回调完成后才决定这次交付的处置。

[OnsMQClient.initProducer](src/main/java/io/ddd4j/mq/ons/OnsMQClient.java)
和 [OnsMQClient.close](src/main/java/io/ddd4j/mq/ons/OnsMQClient.java)
还共享生产者的可用状态及在途发送计数。改关闭顺序时区分“阻止新发送”和“已有发送结束”，否则业务方可能在客户端释放后才得知一条在途消息的结果。

创建 broker 前先验证 group 与 topic，纯空白输入应被拒绝。生产者启动失败时清理本模块创建的实例。注入的 producer
保留调用者的所有权。消费失败的重试结果要映射为 ONS 协议动作。

## 按改动定位源码

| 源码入口                                                                  | 维护时关注的行为                                                                    |
|---------------------------------------------------------------------------|-------------------------------------------------------------------------------------|
| [OnsMQClient](src/main/java/io/ddd4j/mq/ons/OnsMQClient.java)             | 查关闭期间的发送失败时，沿开始发送、结束发送和 shutdown 追踪正在执行的发送操作。    |
| [OnsAcknowledgment](src/main/java/io/ddd4j/mq/ons/OnsAcknowledgment.java) | 回调返回给 ONS 的 Action 决定消费结果。检查异常、显式重试和成功处理时的原生返回值。 |

## 排查顺序

关闭时是否等待在途发送与消费失败后是否重试是两条独立路径，复现材料分别保留发送时序和回调结果。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                                                                                             |
|----------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 消费者启动失败后可用新生产者重试 | [OnsRollbackRetryTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-ons/src/test/java/io/ddd4j/mq/ons/OnsRollbackRetryTest.java) · `requiredConsumerFailureAllowsRetryWithNewOwnedProducer`   |
| 自建 producer 启动失败后的回收   | [OnsProducerLifecycleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-ons/src/test/java/io/ddd4j/mq/ons/OnsProducerLifecycleTest.java) · `failedOwnedProducerStartShutsDownCreatedProducer` |

## 回归

优先运行 [OnsRollbackRetryTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-ons/src/test/java/io/ddd4j/mq/ons/OnsRollbackRetryTest.java)、[OnsProducerLifecycleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-ons/src/test/java/io/ddd4j/mq/ons/OnsProducerLifecycleTest.java)、[ConsumerGroupParityTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-ons/src/test/java/io/ddd4j/mq/ons/ConsumerGroupParityTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-ons -am -Dtest=OnsRollbackRetryTest,OnsProducerLifecycleTest,ConsumerGroupParityTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-ons -am verify
```
