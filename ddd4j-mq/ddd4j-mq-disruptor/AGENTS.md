# ddd4j-mq-disruptor

## 环形缓冲区能保证哪一段交付

[DisruptorMQClient.initProducer](src/main/java/io/ddd4j/mq/disruptor/DisruptorMQClient.java)
领取序列、写入槽位并发布，消费处理器取出内容并把 [DisruptorAcknowledgment](src/main/java/io/ddd4j/mq/disruptor/DisruptorAcknowledgment.java)
交给 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java) 执行监听逻辑。`ack`
在本地标记完成。要求重新入队时，[DisruptorAcknowledgment.nack](src/main/java/io/ddd4j/mq/disruptor/DisruptorAcknowledgment.java)
把原事件字段复制进另一个槽位，获得新的序列。槽位复用意味着不能把序列当作跨重投的业务标识。

这里连接的是同一进程内的生产者和消费者。队列容量、等待策略和消费速度决定背压。进程重启后的可恢复性需要上层的持久记录。修改重投时同时核对消息
ID 和新槽位的序列。

事件携带原始 topic 时避免再次拼接路由。事件缺少 namespace 时使用配置值。修改 ring buffer
发布或消费者匹配时，断言目标订阅者恰好收到一次，防止同进程重复交付。

## 按改动定位源码

| 源码入口                                                                        | 维护时关注的行为                                                                         |
|---------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [DisruptorMQClient](src/main/java/io/ddd4j/mq/disruptor/DisruptorMQClient.java) | 沿缓冲区容量归一化、ring buffer 启动和关闭追踪资源。查丢消息时保留发布与停止的相对顺序。 |
| [DisruptorEvent](src/main/java/io/ddd4j/mq/disruptor/DisruptorEvent.java)       | 事件槽位会被复用，修改载荷时检查下一次使用槽位是否能看到上一次的数据。                   |
| [WaitStrategys](src/main/java/io/ddd4j/mq/disruptor/util/WaitStrategys.java)    | 消费等待策略在此选择。先核对配置到原生策略的映射，再解释空闲 CPU 或等待时间变化。        |

## 排查顺序

进程内投递的观察点是消费者是否收到完整的事件。进程重启后的恢复不能从 ring buffer 成功发布推断。

## 已有行为用例

| 要核对的行为          | 对应用例                                                                                                                                                             |
|-----------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 原始 topic 仅路由一次 | [DisruptorAdapterContractTest](src/test/java/io/ddd4j/mq/disruptor/DisruptorAdapterContractTest.java) · `shouldDeliverRawTopicExactlyOnceWithoutComposingRouteTwice` |

## 回归

优先运行 [DisruptorAdapterContractTest](src/test/java/io/ddd4j/mq/disruptor/DisruptorAdapterContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-disruptor -am -Dtest=DisruptorAdapterContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-disruptor -am verify
```
