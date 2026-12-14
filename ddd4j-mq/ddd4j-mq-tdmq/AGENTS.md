# ddd4j-mq-tdmq

## 原生 Pulsar 路径与宿主提供的 SDK 路径

[TdmqMQClient.initProducer](src/main/java/io/ddd4j/mq/tdmq/TdmqMQClient.java)
和 [TdmqMQClient.initConsumer](src/main/java/io/ddd4j/mq/tdmq/TdmqMQClient.java)
在原生模式下委托 [PulsarMQClient](../ddd4j-mq-pulsar/src/main/java/io/ddd4j/mq/pulsar/PulsarMQClient.java)。显式设置
broker publisher 或 subscriber 的接入则走 TDMQ 的回调接口，宿主负责把实际 SDK 的发布、订阅和确认行为接起来。变更前应先确认实际采用的接入方式。

[TdmqAcknowledgment](src/main/java/io/ddd4j/mq/tdmq/TdmqAcknowledgment.java)
把监听器的处置转交给注入的确认回调。核对自定义适配器时，要看回调是否带回消息元数据以及重投标志。核对原生模式则顺着 Pulsar
实现查对应的订阅和资源关闭逻辑。

竞争的 ack 和 nack 最多触发一次成功的协议操作。回调失败要保留重试机会。关闭后拒绝新的生产或消费初始化，同时避免同一订阅被重复关闭。

## 按改动定位源码

| 源码入口                                                                     | 维护时关注的行为                                                                                                   |
|------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------|
| [TdmqMQClient](src/main/java/io/ddd4j/mq/tdmq/TdmqMQClient.java)             | 先确定当前原生模式和实际 Pulsar 参数，再定位生产、订阅和资源释放。保存最终生效的连接配置有助于区分协议与配置问题。 |
| [TdmqAcknowledgment](src/main/java/io/ddd4j/mq/tdmq/TdmqAcknowledgment.java) | 沿原生消息和订阅对象追到确认。消费者异常时重点检查消息是否会被再次交付。                                           |

## 排查顺序

区分 TDMQ 接入参数的映射和 Pulsar 协议行为。通用协议集成用例能覆盖后者，云端租户权限和接入点仍要在目标环境判断。

## 已有行为用例

| 要核对的行为             | 对应用例                                                                                                                                                                                                                                   |
|--------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 确认回调失败后可重试     | [TdmqAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/tdmq/TdmqAcknowledgmentContractTest.java) · `failedCallbackLeavesAcknowledgmentRetryable`                                                                                       |
| 已关闭的生产句柄拒绝发送 | [TdmqClientLifecycleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-tdmq/src/test/java/io/ddd4j/mq/tdmq/TdmqClientLifecycleTest.java) · `producerHandleRejectsPublishAfterClose` |

## 回归

优先运行 [TdmqAcknowledgmentContractTest](src/test/java/io/ddd4j/mq/tdmq/TdmqAcknowledgmentContractTest.java)、[TdmqClientLifecycleTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-tdmq/src/test/java/io/ddd4j/mq/tdmq/TdmqClientLifecycleTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-tdmq -am -Dtest=TdmqAcknowledgmentContractTest,TdmqClientLifecycleTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-tdmq -am verify
```
