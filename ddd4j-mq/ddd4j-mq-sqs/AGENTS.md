# ddd4j-mq-sqs

## 一次 SQS 交付的有效凭据是 receipt handle

[SqsMQClient.initConsumer](src/main/java/io/ddd4j/mq/sqs/SqsMQClient.java)
拉取消息后通过 [MQClient.consume](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java) 分派，把队列 URL 和本次交付的
receipt handle
交给 [SqsAcknowledgment](src/main/java/io/ddd4j/mq/sqs/SqsAcknowledgment.java)。[SqsAcknowledgment.ack](src/main/java/io/ddd4j/mq/sqs/SqsAcknowledgment.java)
用 handle 删除消息。允许重投时，`nack(true)` 将可见性超时改为零，让它重新可取。不要求重投时删除消息，禁用重投配置时则拒绝该操作。

同一条业务消息再次收到时可能带新的 handle。延迟重试、处理超时与重复消费应放在可见性窗口和业务幂等的语境下判断。发布侧的
message ID 不能拿来删除接收侧的消息。

发送端使用冻结的因果属性，成功后记录日志不应再次序列化消息。消费流程在成功后删除。先让 listener 失败，再观察同一消息重新交付，成功后才消失。

## 按改动定位源码

| 源码入口                                                                  | 维护时关注的行为                                                                                        |
|---------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| [SqsMQClient](src/main/java/io/ddd4j/mq/sqs/SqsMQClient.java)             | 从队列接收和消息属性恢复追到 listener 调用。排查重复交付时区分应用消息标识与本次接收的 receipt handle。 |
| [SqsAcknowledgment](src/main/java/io/ddd4j/mq/sqs/SqsAcknowledgment.java) | 成功路径追到删除请求。对照失败后的可见性处理及下一次接收使用的句柄。                                    |

## 排查顺序

定位消息重新可见时保留队列地址、可见性时间和删除结果。handler 正常返回本身不能证明消息已经被 SQS 删除。

## 已有行为用例

| 要核对的行为             | 对应用例                                                                                                                                                                                                                                                 |
|--------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 因果头写入原生消息属性   | [SqsAdapterContractTest](src/test/java/io/ddd4j/mq/sqs/SqsAdapterContractTest.java) · `shouldPublishFrozenCausalityHeadersAsNativeAttributes`                                                                                                            |
| SQS 发布、接收及删除消息 | [SqsBrokerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-sqs/src/test/java/io/ddd4j/mq/sqs/SqsBrokerIntegrationTest.java) · `publishesConsumesAndDeletesMessageThroughSqsProtocol` |

## 回归

优先运行 [SqsAdapterContractTest](src/test/java/io/ddd4j/mq/sqs/SqsAdapterContractTest.java)、[SqsBrokerIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-sqs/src/test/java/io/ddd4j/mq/sqs/SqsBrokerIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-sqs -am -Dtest=SqsAdapterContractTest,SqsBrokerIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-sqs -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker
往返。
