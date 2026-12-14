# ddd4j-mq-core

## 把领域事实送出事务的三个交接点

1. [IntegrationEventOutboxMapper](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/IntegrationEventOutboxMapper.java)
   负责把待集成的业务事件映射为可投递记录，[OutboxIntegrationEventWriter](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/OutboxIntegrationEventWriter.java)
   将记录交给存储。要和业务修改一起回滚，装配方须为追加操作提供同一个事务。
2. [MQOutboxDispatcher.dispatch](src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java)
   领取记录、调用发送器，成功后标记已发送。失败后按 [MQDeliveryPolicy](src/main/java/io/ddd4j/mq/delivery/MQDeliveryPolicy.java)
   重排或结束重试。发送已成功而状态更新未完成时，下一轮仍可能再发。
3. 消费侧 [MQInboxProcessor.process](src/main/java/io/ddd4j/mq/delivery/MQInboxProcessor.java)
   使用消费方与消息标识登记，决定是否执行本次业务处理。每个传输插件仍须把 ACK 映射到各自的 broker 机制。

[MQClient.init](src/main/java/io/ddd4j/mq/MQClient.java)
管理客户端与监听器的装配、启动状态及部分初始化失败时的回收。注册成功、消息发送成功、消费业务成功对应上面不同的边界。增加协议时复用已有投递契约，增加可靠性策略时先确定它应在哪个事务生效。

```mermaid
sequenceDiagram
  participant B as 业务事务
  participant O as Outbox 存储
  participant D as Dispatcher
  participant S as 消息发送器
  B->>O: 追加待发记录，随业务提交
  D->>O: 领取记录和租约
  D->>S: 发送
  alt 发送成功
    D->>O: 按持有者标记已发布
  else 发送失败
    D->>O: 按重试策略重排或终止
  end
```

改变初始化顺序时让必需的 listener 启动失败一次，确认之前创建的 publisher 及资源被回收。保留原构造器的默认要求。持久化投递的失败语义在
core 定义，再由各 broker 映射为协议动作。

实现入口见 [MQClient](src/main/java/io/ddd4j/mq/MQClient.java)、[MQDeliveryPolicy](src/main/java/io/ddd4j/mq/delivery/MQDeliveryPolicy.java)。

## 按改动定位源码

| 源码入口                                                                         | 维护时关注的行为                                                                             |
|----------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------|
| [MQClient](src/main/java/io/ddd4j/mq/MQClient.java)                              | 从生产端、消费端初始化追到启动失败时的回滚。资源所有者决定谁应关闭客户端。                   |
| [MQInboxProcessor](src/main/java/io/ddd4j/mq/delivery/MQInboxProcessor.java)     | 检查同一消费方收到相同消息标识时，去重记录和业务处理是否共享正确的事务结果。                 |
| [MQOutboxDispatcher](src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java) | 从领取记录追到发送、确认、失败重排。排查重复投递时保留记录标识、持有者、尝试次数和最终状态。 |

## 排查顺序

生产确认、消费确认及 outbox 状态更新发生在不同边界。定位故障时从最后一次已经成功的持久化操作开始。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                          |
|----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 必需监听器失败时回收发布器及资源 | [MQClientInitializationContractTest](src/test/java/io/ddd4j/mq/MQClientInitializationContractTest.java) · `requiredListenerFailureRollsBackPublisherAndResources` |
| 缺少存储器时先于业务处理失败     | [MQClientPersistenceContractTest](src/test/java/io/ddd4j/mq/MQClientPersistenceContractTest.java) · `persistShouldFailBeforeBusinessHandlerWhenStorerIsMissing`   |

## 回归

优先运行 [MQClientInitializationContractTest](src/test/java/io/ddd4j/mq/MQClientInitializationContractTest.java)、[MQClientPersistenceContractTest](src/test/java/io/ddd4j/mq/MQClientPersistenceContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-core -am -Dtest=MQClientInitializationContractTest,MQClientPersistenceContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-core -am verify
```
