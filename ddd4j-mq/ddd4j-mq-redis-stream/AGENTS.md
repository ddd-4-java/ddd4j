# ddd4j-mq-redis-stream

## Redis Stream 的确认必须携带三个坐标

[RedisStreamMQClient.initProducer](src/main/java/io/ddd4j/mq/redisstream/RedisStreamMQClient.java)
通过 [RedisStreamOperations.add](src/main/java/io/ddd4j/mq/redisstream/RedisStreamOperations.java) 写入
stream。消费侧创建组，再调用 [RedisStreamOperations.readGroup](src/main/java/io/ddd4j/mq/redisstream/RedisStreamOperations.java)
读取组内消息，交给监听器。[RedisStreamAcknowledgment.ack](src/main/java/io/ddd4j/mq/redisstream/RedisStreamAcknowledgment.java)
使用 stream、group 和原始 entryId 三者调用 XACK。业务事件 ID 用于业务侧关联，不能代替 Redis 的条目 ID。`nack(true)` 保留
pending 条目并防止后续自动
XACK，监听器可经 [Acknowledgment](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/message/Acknowledgment.java) 表达这次处置。

Jedis、Lettuce、Redisson 分别实现同一个操作接口。切换驱动时要核对读出的字段、组和 entryId 能完整传到确认端。若 pending
持续增长，应沿实际组的读取与确认查找断点，改缓存序列化不会推进消费组。

手工确认映射到 XACK。并发 nack 与正在执行的 XACK 之间必须按最终确认结果决定是否重排队。只断言本地布尔状态会漏掉竞态。变更记录编码后，用既有公开字段做
JSON 往返。

## 按改动定位源码

| 源码入口                                                                                          | 维护时关注的行为                                                                         |
|---------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [RedisStreamMQClient](src/main/java/io/ddd4j/mq/redisstream/RedisStreamMQClient.java)             | 沿 stream 键和消费组追到记录读取、消息恢复及确认。记录实际使用的 Redis 客户端实现。      |
| [RedisStreamOperations](src/main/java/io/ddd4j/mq/redisstream/RedisStreamOperations.java)         | 不同驱动的 stream 操作在这里汇合。调整一条驱动路径时，核对记录标识、字段和值的共同契约。 |
| [RedisStreamAcknowledgment](src/main/java/io/ddd4j/mq/redisstream/RedisStreamAcknowledgment.java) | 确认依赖对应 stream、group 和 record ID。消息仍在 pending 时用这三项定位确认对象。       |

## 排查顺序

消费组读取、待确认记录和 XACK 需要按同一条记录关联。只比对发布者返回的记录 ID 无法确认因果头和载荷已经被正确恢复。

## 已有行为用例

| 要核对的行为                      | 对应用例                                                                                                                                                                                                                                                                     |
|-----------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 从 Stream 字段恢复消费因果信息    | [RedisStreamNativeCausalityIT](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-redis-stream/src/test/java/io/ddd4j/mq/redisstream/RedisStreamNativeCausalityIT.java) · `nativeConsumerRestoresCausalityFromStreamFields` |
| XACK 失败后可使用同一确认对象重试 | [RedisStreamBrokerAdapterTest](src/test/java/io/ddd4j/mq/redisstream/RedisStreamBrokerAdapterTest.java) · `failedXackMustRemainRetryableOnSameAcknowledgment`                                                                                                                |

## 回归

优先运行 [RedisStreamBrokerAdapterTest](src/test/java/io/ddd4j/mq/redisstream/RedisStreamBrokerAdapterTest.java)、[RedisStreamRecordJsonContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-redis-stream/src/test/java/io/ddd4j/mq/redisstream/RedisStreamRecordJsonContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-redis-stream -am -Dtest=RedisStreamBrokerAdapterTest,RedisStreamRecordJsonContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-redis-stream -am verify
```
