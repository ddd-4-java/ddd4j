# ddd4j-mq-spring

## 从 Spring Bean 到已启动的 MQ 监听器

[MQListenerBeanPostProcessor.postProcessAfterInitialization](src/main/java/io/ddd4j/mq/spring/registry/MQListenerBeanPostProcessor.java)
在 Bean 初始化后识别监听定义，把
Bean、方法和路由信息组装成核心监听描述。[MQListenerRegistrar.onContextRefreshed](src/main/java/io/ddd4j/mq/spring/registry/MQListenerRegistrar.java)
在容器刷新后收集描述与客户端，再调用 [MQClient.init](../ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java)。因此注解被扫描到和
broker 端完成订阅是两个时间点。

容器关闭由 [MQListenerRegistrar.destroy](src/main/java/io/ddd4j/mq/spring/registry/MQListenerRegistrar.java)
释放自己启动的资源。修改代理类识别、重复刷新或多客户端接入时，核对同一个 Bean 方法最终注册的次数及所属客户端。消息如何确认仍由实际的传输模块决定。

从监听 Bean 的发现追到客户端初始化。必需客户端失败应传出 context refresh。销毁路径按创建顺序逆序关闭且每个客户端仅一次。消息的
ack、重投和协议头归具体 broker。

## 按改动定位源码

| 源码入口                                                                                                  | 维护时关注的行为                                                           |
|-----------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------|
| [MQListenerBeanPostProcessor](src/main/java/io/ddd4j/mq/spring/registry/MQListenerBeanPostProcessor.java) | 监听 Bean 在此被发现。查重复注册时保留 Bean 名称、目标方法和代理后的类型。 |
| [MQListenerRegistrar](src/main/java/io/ddd4j/mq/spring/registry/MQListenerRegistrar.java)                 | 从发现的监听方法追到监听器注册和实际客户端，检查生命周期及注销的归属。     |

## 排查顺序

处理找不到监听方法时先看容器是否扫描到 Bean，再看参数转换和注册。仅能创建客户端不能证明方法已被绑定。

## 已有行为用例

| 要核对的行为                           | 对应用例                                                                                                                                                                                                                                                                                  |
|----------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 必需客户端初始化失败使容器刷新失败     | [MQListenerLifecycleContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-spring/src/test/java/io/ddd4j/mq/spring/registry/MQListenerLifecycleContractTest.java) · `requiredClientInitializationFailureEscapesContextRefresh` |
| 监听器发现与 broker 投递协议的职责边界 | [SpringMqBridgeContractTest](src/test/java/io/ddd4j/mq/spring/registry/SpringMqBridgeContractTest.java) · `shouldDiscoverListenerWithoutDefiningBrokerMessageSemantics`                                                                                                                   |

## 回归

优先运行 [MQListenerLifecycleContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-mq/ddd4j-mq-spring/src/test/java/io/ddd4j/mq/spring/registry/MQListenerLifecycleContractTest.java)、[SpringMqBridgeContractTest](src/test/java/io/ddd4j/mq/spring/registry/SpringMqBridgeContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-spring -am -Dtest=MQListenerLifecycleContractTest,SpringMqBridgeContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-mq/ddd4j-mq-spring -am verify
```
