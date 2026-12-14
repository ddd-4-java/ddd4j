# ddd4j-mq：消息边界、协议适配与可恢复投递

## 为什么 DDD4J 需要这一组模块

业务代码用领域事件描述发生过的事。把事件交给另一个进程时，还要回答三个问题：用什么作为稳定的消息身份，什么时候算 broker
已接收，失败后从哪个位置继续。Kafka 的分区与 offset、RabbitMQ 的 channel 与 delivery tag、SQS 的可见性与 receipt handle
各有约束。DDD4J 把公共消息契约和投递协调放进 `mq-core`
，由协议适配器使用真实客户端兑现语义，由应用决定公开哪些事件、怎么接入事务和如何处理重复交付。 [Core 领域事件发布接口](../ddd4j-core/src/main/java/io/ddd4j/core/ddd/event/DomainEventPublisher.java) · [集成事件与可靠投递 ADR](../docs/adr/0007-integration-event-delivery-and-projection-commit.md)

`ddd4j-mq` 是 Maven 聚合 POM，当前 `2.0.x` 下纳管 **15 个子工件**，包括 Core、Spring 桥接和 13 个传输工件。Data 为
JPA、MyBatis、MyBatis-Plus、Panache 和 R2DBC 分别提供消息存储。消费方按需选工件。Core 依赖 `ddd4j-core`，具体协议依赖各自的
SDK，Spring 桥接遵循 Spring 6。Spring Boot 自动装配位于外部脚手架。实际模块以 reactor 和 POM
为准。 [聚合 POM](pom.xml) · [MQ Core POM](ddd4j-mq-core/pom.xml) · [Spring 桥接 POM](ddd4j-mq-spring/pom.xml) · [发布 BOM](../ddd4j-bom/pom.xml#L187)

## 公共职责落在哪个包

| 包或工件                        | 由它负责的决定                                                                                                                                                                                                                                                                                                                                                    |
|---------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Core 根包                       | `MQClient` 规定初始化、消费分派、物理 topic 和分区键等公共入口。`MQProperties` 与 `BrokerType` 提供选择或参数，`MQPublisherRegistration` 管在 Core `BaseContext` 中登记和撤销的 producer。 [Core 根包](ddd4j-mq-core/src/main/java/io/ddd4j/mq/)                                                                                                                  |
| Core `annotation` / `listener`  | `@MQEventListener` 声明监听配置，`MQListener` 保存 bean、方法、group、namespace、tags、业务支持项和是否必需。容器怎么找到实际 Bean 由桥接负责。 [监听注解](ddd4j-mq-core/src/main/java/io/ddd4j/mq/annotation/MQEventListener.java) · [监听描述](ddd4j-mq-core/src/main/java/io/ddd4j/mq/listener/MQListener.java)                                                |
| Core `event` / `serialization`  | `MQEvent`、`DomainEventCarrier` 和 `MqDomainEventPublisher` 承担普通消息与领域事件的发布兼容路径。`MQEventStorer` 是按配置调用的收件存储钩子，`JsonMQEventSerialization` 规定默认消息 JSON 编解码。 [事件包](ddd4j-mq-core/src/main/java/io/ddd4j/mq/event/) · [JSON 序列化](ddd4j-mq-core/src/main/java/io/ddd4j/mq/serialization/JsonMQEventSerialization.java) |
| Core `message` / `util`         | `Acknowledgment` 暴露原生交付的操作及句柄访问，能力由实际实现决定。`MessageHeaders` 定义消息协议与兼容头，`TagMatcher` 处理标签表达式。消费组、订阅与最终确认跟随实际协议。 [消息包](ddd4j-mq-core/src/main/java/io/ddd4j/mq/message/) · [TagMatcher](ddd4j-mq-core/src/main/java/io/ddd4j/mq/util/TagMatcher.java)                                               |
| Core `lifecycle`                | 管理由客户端登记的资源、启动检查点、状态快照、错误归因和 readiness。由宿主调用启动和停止，资源按创建时的归属释放。 [生命周期包](ddd4j-mq-core/src/main/java/io/ddd4j/mq/lifecycle/)                                                                                                                                                                               |
| Core `integration` / `delivery` | `integration` 定义公开事件信封、映射和可重试的写入结果。`delivery` 定义 Outbox、Inbox、租约、重排、观察端口及协调器。真正的事务、持久化、派发触发点和 broker 回执来自应用装配。 [集成事件包](ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/) · [可靠投递包](ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/)                                              |
| Spring `config` / `registry`    | 显式配置纯 Spring 的属性与组件。Bean 后处理器收集监听方法，Registrar 在容器刷新时调用实际客户端，退出时关闭。 [Spring 指南](ddd4j-mq-spring/AGENTS.md)                                                                                                                                                                                                            |
| Data 消息存储适配器             | [五种接入方式](../ddd4j-data/AGENTS.md#独立选择消息存储)按业务资源选择。MyBatis 系列共享会话，JPA 和 Panache 使用持久化上下文，R2DBC 借用响应式连接。派发在独立短事务中领取与确认。                                                                                                                                                                               |

## 普通发布和监听怎样穿过适配器

若宿主把 `MqDomainEventPublisher` 用作 Core 的 `DomainEventPublisher`，`publish` 会先把原事件序列化成
`DomainEventCarrier`，保留 Java 事件类型、事件 ID、租户及因果信息，然后调用 `MQEvent.publish`。该入口补齐默认主题、租户和缺失的消息
ID，使用显式 broker 或缺省配置寻找 publisher。目标找不到时可回退到注册表里唯一的实例。没有可用发布器时只记录警告并返回。能否等待
broker 确认还要继续追到该 producer
的实现。 [领域事件发布](ddd4j-mq-core/src/main/java/io/ddd4j/mq/event/MqDomainEventPublisher.java) · [MQEvent.publish](ddd4j-mq-core/src/main/java/io/ddd4j/mq/event/MQEvent.java#L215)

以 RabbitMQ 收消息为例，`RabbitMQClient.initConsumer` 同步声明并绑定队列，注册 `basicConsume`。收到消息后用
`MQListener.payloadType()` 指定的类型解码，再转交 `MQClient.consume`。Core 检查业务支持项，绑定消息中的租户，如果
`persist=true` 则先调用 `MQEventStorer`，最后反射调用监听方法并清理 `ThreadContext`。Core
当前只向方法传入一个事件对象。原生确认或重投在适配器的消费回调中执行，`persist=true` 也不会自动提供 Inbox
去重和消费事务。 [RabbitMQ 消费](ddd4j-mq-rabbitmq/src/main/java/io/ddd4j/mq/rabbitmq/RabbitMQClient.java#L314) · [Core 消费分派](ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java#L343)

跨语言交付应核对原生消息属性中的 `ddd4j-message-id`、`X-Correlation-Id` 与 `X-Causation-Id`，并保留适配器对旧头或载荷的兼容读取。业务消息
ID、broker 的交付句柄和分区位置服务于不同的操作。基于 topic、namespace、tag 和 group 修改发布或订阅规则时，也要检查实际
broker
名称和双方物理路由能否对上。 [MQEvent.headerMap](ddd4j-mq-core/src/main/java/io/ddd4j/mq/event/MQEvent.java#L148) · [协议头](ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQDeliveryHeaders.java) · [主题解析](ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java#L463)

### Spring 如何把监听 Bean 接到就绪状态

纯 Spring 宿主可显式导入属性配置与注册配置，前者从 `Environment` 读取 `ddd4j.mq.*`，后者接收已经装配的客户端、序列化器和可选存储钩子。外部
Boot
宿主也可只导入注册配置，并自行绑定属性和提供客户端。 [属性配置](ddd4j-mq-spring/src/main/java/io/ddd4j/mq/spring/config/Ddd4jMQPropertiesConfiguration.java) · [注册配置](ddd4j-mq-spring/src/main/java/io/ddd4j/mq/spring/config/Ddd4jMQRegistrarConfiguration.java)

`MQListenerBeanPostProcessor` 在已初始化 Bean 的目标类上找到注解方法，保存实际 Bean 和方法描述。默认 group 由应用名与方法名组成。
`MQListenerClasspathScanner` 是独立的 BeanDefinition 阶段工具，当前 Registrar 的运行时收集链直接使用后处理器的结果。根容器刷新后，Registrar
遍历注入的客户端，依次调用 `init` 和 `start`，`MQClient.init` 自己检查开关和 broker 是否匹配。失败会回传给
Spring，并进入逆序关闭路径。 [Bean 发现](ddd4j-mq-spring/src/main/java/io/ddd4j/mq/spring/registry/MQListenerBeanPostProcessor.java#L93) · [类路径扫描](ddd4j-mq-spring/src/main/java/io/ddd4j/mq/spring/registry/MQListenerClasspathScanner.java) · [容器刷新与销毁](ddd4j-mq-spring/src/main/java/io/ddd4j/mq/spring/registry/MQListenerRegistrar.java#L91)

Core 初始化为本轮和每个监听器记录资源检查点。必需订阅失败时回滚本轮，将启动置为 `FAILED`。可选订阅失败时清理该监听器新建的资源，其他监听器继续，最终保留
`DEGRADED`。producer
撤销会检查实例归属，以免旧注册的关闭覆盖后来生效的同名注册。适配器释放自己创建的连接和消费者，传入的共享资源由原所有者管理。 [MQClient.init](ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQClient.java#L110) · [资源栈](ddd4j-mq-core/src/main/java/io/ddd4j/mq/lifecycle/MQClientLifecycle.java) · [producer 注册](ddd4j-mq-core/src/main/java/io/ddd4j/mq/MQPublisherRegistration.java)

Spring 就绪贡献者检查配置选中的 broker。禁用 MQ 时报告就绪，缺少匹配客户端则报告 `MISSING`，已选客户端只有 `READY` 时就绪，
`DEGRADED` 同样返回未就绪。如果宿主同时装配 Spring Runtime 的就绪注册表，WebMVC 可将这一结果汇入统一的 200/503
端点。监听器启动状态用于描述客户端装配，实际消息往返要观察对应的业务路由和
broker。 [MQ 就绪装配](ddd4j-mq-spring/src/main/java/io/ddd4j/mq/spring/config/Ddd4jMQRegistrarConfiguration.java#L96) · [Spring 注册表](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/config/SpringCoreConfig.java) · [WebMVC 就绪入口](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/Ddd4jWebMvcReadinessController.java)

## 业务提交之后怎样恢复投递

应用使用 `IntegrationEventMapper` 将领域事件映射为版本化的 `IntegrationEventEnvelope`。稳定业务事件名和 schemaVersion
是公开契约，Java 类型和字段怎么变化由领域与事件映射分别维护。`IntegrationEventOutboxMapper` 将信封的 eventId 同时写为记录的消息
ID 和消息头，随后 `OutboxIntegrationEventWriter` 写待发记录并返回 `STORED_FOR_RETRY`
。这个结果可以在尚未提交的业务事务中返回，应用要等事务实际提交后再判定记录已持久化。 [集成信封](ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/IntegrationEventEnvelope.java) · [信封映射](ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/IntegrationEventOutboxMapper.java#L52) · [同步写入器](ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/OutboxIntegrationEventWriter.java#L51)

**订单样例有两个明确入口。** `CatalogService.place` 在事务回调中保存订单，只有装配了可靠 writer
时才把映射后的事件一并追加，普通领域事件发布发生在事务回调之后。默认 `CatalogRuntime` 使用未传入可靠 writer 的构造方式。已有
`ReliableOrderEndToEndTest` 显式装配 Spring/JPA 写入器与派发器，以原生 Kafka 和 RabbitMQ 实现 `MQOutboxSender`
，并在消费事务结束后提交 offset 或确认交付。这一用例走可靠路径，普通 Web
样例仍按默认装配运行。 [应用服务](../ddd4j-samples/ddd4j-sample-order-application/src/main/java/io/ddd4j/sample/order/app/CatalogService.java#L136) · [默认启动](../ddd4j-samples/ddd4j-sample-order-start/src/main/java/io/ddd4j/sample/order/start/CatalogRuntime.java#L109) · [可靠订单用例](../ddd4j-samples/ddd4j-sample-order-application/src/test/java/io/ddd4j/sample/order/app/integration/ReliableOrderEndToEndTest.java)

```mermaid
sequenceDiagram
    participant A as 业务服务
    participant O as Outbox 存储
    participant D as 派发器
    participant B as Broker
    participant C as 消费方
    A->>O: 用业务事务写入待发记录
    Note over A,O: 业务状态与 Outbox 一起提交
    D->>O: 在短事务内领取，登记租约和尝试次数
    D->>B: 事务外发送，等待原生确认
    alt 已确认且仍持有租约
        D->>O: 按持有者标记已发布
    else 发送报错
        D->>O: 按重试策略重排或标记 DEAD
    else 发送成功但存储确认失败
        Note over D,O: 保留现有状态，过期记录可被接管并重发
    end
    B->>C: 交付稳定 messageId
    Note over C: 同一事务中登记 Inbox 和写业务
    C->>B: 成功提交后确认原生交付
```

### 发送、落库确认和消费提交各有失败窗口

- **领取与发送。** `claim` 只领取到期记录或租约可接管的记录，领取时增加尝试次数。`MQOutboxDispatcher` 在领取事务之外调用
  `MQOutboxSender.send`，由注入的 sender 负责等待原生回执。发送失败时尝试重排，达到策略上限进入 `DEAD`，可经存储的 `replay`
  重新开放。`availableAt`
  表达持久化记录最早可发送的时间。 [派发器](ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java#L86) · [发送端口](ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxSender.java) · [存储契约](ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxStore.java)
- **发送成功但无法确认数据库状态。** `markPublished` 校验当前持有者。确认失败记入 `confirmationLost`
  ，派发器不会把已发送的记录立刻重排。若记录仍在原租约下，过期后可被接管。同一事件可能被再次发送，也可能因超时而产生应用尚未得知的成功发送，消费方用稳定
  ID
  处理重复。 [派发确认分支](ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQOutboxDispatcher.java#L100) · [JPA 条件更新](../ddd4j-data/ddd4j-data-mq-store-jpa/src/main/java/io/ddd4j/data/mq/store/jpa/JpaMQOutboxStore.java)
- **消费失败。** `MQInboxProcessor.process` 先按 `consumerId + messageId` 登记，已有记录则跳过业务回调。它依赖调用方用同一事务覆盖去重和业务写入，原生
  ACK 也由消费方在事务完成后执行。当前 JPA 和 R2DBC 的并发首次登记可能产生唯一键冲突，异常交还上层事务处理。OTel
  的观察器记录各分支，但其计数不代表外部事务或 broker
  已提交。 [Inbox 协调器](ddd4j-mq-core/src/main/java/io/ddd4j/mq/delivery/MQInboxProcessor.java#L80) · [JPA 去重](../ddd4j-data/ddd4j-data-mq-store-jpa/src/main/java/io/ddd4j/data/mq/store/jpa/JpaMQInboxStore.java) · [R2DBC 去重](../ddd4j-data/ddd4j-data-mq-store-r2dbc/src/main/java/io/ddd4j/data/mq/store/r2dbc/R2dbcMQInboxStore.java) · [OTel 观察器](../ddd4j-extensions/ddd4j-extension-otel/src/main/java/io/ddd4j/extension/otel/OtelMQDeliveryObserver.java)

### 业务事务写入与事件流 Relay 如何选入口

| 调用情境                              | 当前接线                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
|---------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 订单使用 MyBatis 或 MyBatis-Plus      | [MyBatis](../ddd4j-data/ddd4j-data-mq-store-mybatis/AGENTS.md) 接收业务 `SqlSession`，[Plus](../ddd4j-data/ddd4j-data-mq-store-mybatisplus/AGENTS.md) 接收业务 `BaseMapper`。追加、去重与订单写入由同一会话提交。                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| Quarkus Panache                       | [Panache 消息存储](../ddd4j-data/ddd4j-data-mq-store-panache/AGENTS.md) 复用 JPA 实体。业务写入加入 JTA，派发通过 `requiringNew()` 提交。                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| Spring/JPA 业务需要与 Outbox 同一事务 | 显式接入 Spring Runtime 的 `SpringMQDeliveryConfig`。`SpringIntegrationEventWriter` 以 `REQUIRED` 参与匹配的外部事务，经共享 `EntityManager` 调用 JPA Outbox。`SpringOutboxDispatcher` 每轮取得独立 EntityManager 来派发。应用负责提供 sender、触发派发及接入消费事务。 [Spring 配置](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/delivery/SpringMQDeliveryConfig.java) · [事务内写入](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/delivery/SpringIntegrationEventWriter.java) · [Spring 派发入口](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/delivery/SpringOutboxDispatcher.java) |
| 响应式业务需要与记录一起提交          | `R2dbcIntegrationEventWriter.append` 使用不自动提交的业务连接并返回 `Mono<PublishResult>`，Inbox 登记也借用业务连接。领取、确认和重排由 `R2dbcMQOutboxStore` 另开短事务，响应式错误或取消走回滚与释放。 [R2DBC 写入](../ddd4j-data/ddd4j-data-mq-store-r2dbc/src/main/java/io/ddd4j/data/mq/store/r2dbc/R2dbcIntegrationEventWriter.java) · [R2DBC 存储](../ddd4j-data/ddd4j-data-mq-store-r2dbc/src/main/java/io/ddd4j/data/mq/store/r2dbc/R2dbcMQOutboxStore.java)                                                                                                                                                                                         |
| 领域事件已持久化                      | [同步 Relay](ddd4j-mq-core/src/main/java/io/ddd4j/mq/integration/IntegrationEventRelay.java) 读取 Core `EventStore`，[R2DBC Relay](../ddd4j-data/ddd4j-data-mq-store-r2dbc/src/main/java/io/ddd4j/data/mq/store/r2dbc/relay/R2dbcIntegrationEventRelay.java) 读取异步流。收到 ACK 或明确无映射后保存 `position + 1`。保存失败会重读，宿主负责持久化位置、调度和多实例协调。                                                                                                                                                                                                                                                                                  |

## 按实际传输选择子模块

| 传输工件                                          | 维护时最容易混淆的协议行为                                                                                                                                                                                                                                                                                                                            |
|---------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [ActiveMQ / Artemis](ddd4j-mq-activemq/AGENTS.md) | 用 Jakarta JMS。客户端确认由 `Message.acknowledge` 执行，涉及同一 Session 的确认范围，重新交付走 `Session.recover`。改持久订阅时同时追踪 client ID、订阅及 Session。                                                                                                                                                                                  |
| [Disruptor](ddd4j-mq-disruptor/AGENTS.md)         | 进程内 ring buffer。确认只标记槽位对应的处理，显式重投会重新发布一份事件到环中。进程重启后的恢复由其他持久化组件承担。                                                                                                                                                                                                                                |
| [Kafka](ddd4j-mq-kafka/AGENTS.md)                 | producer 等待 `send` 的结果。消费确认提交实际分区的下一条 offset。处理异常且该条未确认时 seek 回失败记录，只中断该分区本批处理，其他分区继续。在同一个 `poll` 中不能跨过失败记录提交。                                                                                                                                                                |
| [Paho MQTT](ddd4j-mq-mqtt/AGENTS.md)              | 使用手动协议确认，收到适当回调结果后由客户端调用 `messageArrivedComplete`。`MqttAcknowledgment` 的状态标记与协议确认分开，MQTT 路径没有通用的原生 nack。                                                                                                                                                                                              |
| [mica-mqtt](ddd4j-mq-mqtt-mica/AGENTS.md)         | 处理连接就绪、QoS 和发送返回状态。消费确认对象只维护本地状态，要求 broker 重新交付会被拒绝。                                                                                                                                                                                                                                                          |
| [NATS](ddd4j-mq-nats/AGENTS.md)                   | JetStream 路径使用原生发布确认、durable 订阅与 ACK/NAK。默认要求 JetStream，发布或订阅失败会向上报告。只有配置允许才会退回 Core NATS。                                                                                                                                                                                                                |
| [ONS](ddd4j-mq-ons/AGENTS.md)                     | SDK 发送与消费回调直接接入阿里云 ONS。消费处置体现为回调返回 `CommitMessage` 或 `ReconsumeLater`。关闭时还要处理在途发送。                                                                                                                                                                                                                            |
| [Pulsar](ddd4j-mq-pulsar/AGENTS.md)               | producer 等待发送结果，消息键参与分区路由。消费确认可选单条或累计，negative acknowledgment 会触发重新交付。                                                                                                                                                                                                                                           |
| [RabbitMQ](ddd4j-mq-rabbitmq/AGENTS.md)           | mandatory publish、unroutable return 和可配置的 publisher confirm 同属发送端。消费端用本次 channel 和 delivery tag 做 ACK/NACK。订阅失败必须由同步注册结果反馈给启动。                                                                                                                                                                                |
| [Redis Stream](ddd4j-mq-redis-stream/AGENTS.md)   | `RedisStreamMQClient` 主链直接使用 Jedis。先读本消费者的 pending，再按配置尝试 XAUTOCLAIM，随后才拉新消息。XACK 确认，要求重投时保留 pending。工件另有 Jedis、Lettuce、Redisson 的操作封装，以及走异步内存队列的 `RedisMQClient` Pub/Sub 路径。 [Stream 客户端](ddd4j-mq-redis-stream/src/main/java/io/ddd4j/mq/redisstream/RedisStreamMQClient.java) |
| [RocketMQ](ddd4j-mq-rocketmq/AGENTS.md)           | 原生发送可按键选择队列，消费批次逐条调用监听器，再把重投决定折回 `CONSUME_SUCCESS` 或 `RECONSUME_LATER`。判断重投范围要看实际批次。                                                                                                                                                                                                                   |
| [SQS](ddd4j-mq-sqs/AGENTS.md)                     | 按队列 URL 和本次 receipt handle 删除或调整可见性。允许重投时将可见性设为零，业务 ID 用于关联与去重。                                                                                                                                                                                                                                                 |
| [TDMQ](ddd4j-mq-tdmq/AGENTS.md)                   | 原生路径委托 Pulsar，也允许传入 SDK 发布和订阅回调。回调缺失时存在明确用于测试的内存回退，判断真实交付时先核对当前选中的路径。                                                                                                                                                                                                                        |

Kafka 的 `handleRecord` 和 RabbitMQ 的消费注册能帮助定位两类跨模块故障。前者处理“同一个 poll
中一条失败后该保留哪些进度”，后者处理“谁把订阅失败报告给启动状态”。两者分别应沿分区和当前通道追踪。 [Kafka 消费循环](ddd4j-mq-kafka/src/main/java/io/ddd4j/mq/kafka/KafkaMQClient.java) · [RabbitMQ 注册与确认](ddd4j-mq-rabbitmq/src/main/java/io/ddd4j/mq/rabbitmq/RabbitMQClient.java)

## 修改后按哪一层核实

| 要核对的结果                                   | 已有验证入口                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
|------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 必需订阅回滚、可选订阅降级、并发注册与关闭归属 | [MQClientInitializationContractTest](ddd4j-mq-core/src/test/java/io/ddd4j/mq/MQClientInitializationContractTest.java) · [MQStartupStatusTest](ddd4j-mq-core/src/test/java/io/ddd4j/mq/lifecycle/MQStartupStatusTest.java) · [MQListenerLifecycleContractTest](ddd4j-mq-spring/src/test/java/io/ddd4j/mq/spring/registry/MQListenerLifecycleContractTest.java)                                                                                                                                                                                                                                                                               |
| 消息头、收件钩子、原生失败重投和订阅结果       | [MQEventHeaderMapTest](ddd4j-mq-core/src/test/java/io/ddd4j/mq/event/MQEventHeaderMapTest.java) · [MQClientPersistenceContractTest](ddd4j-mq-core/src/test/java/io/ddd4j/mq/MQClientPersistenceContractTest.java) · [KafkaConsumerBatchRetryTest](ddd4j-mq-kafka/src/test/java/io/ddd4j/mq/kafka/KafkaConsumerBatchRetryTest.java) · [RabbitMQ 容器往返](ddd4j-mq-rabbitmq/src/test/java/io/ddd4j/mq/rabbitmq/RabbitMQContainerIntegrationTest.java)                                                                                                                                                                                        |
| 投递事务、租约接管和确认丢失                   | [核心派发契约](ddd4j-mq-core/src/test/java/io/ddd4j/mq/delivery/MQOutboxDispatcherTest.java) · [核心 Inbox 契约](ddd4j-mq-core/src/test/java/io/ddd4j/mq/delivery/MQInboxProcessorTest.java) · [JPA PostgreSQL 用例](../ddd4j-data/ddd4j-data-mq-store-jpa/src/test/java/io/ddd4j/data/mq/store/jpa/JpaMQDeliveryStorePostgresIT.java) · [R2DBC PostgreSQL 用例](../ddd4j-data/ddd4j-data-mq-store-r2dbc/src/test/java/io/ddd4j/data/mq/store/r2dbc/R2dbcMQDeliveryStorePostgresIT.java)                                                                                                                                                    |
| 跨模块装配与事件流恢复                         | [Spring 配置集成](../ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/delivery/SpringMQDeliveryIntegrationTest.java) · [MySQL 与 Kafka/RabbitMQ 可靠订单](../ddd4j-samples/ddd4j-sample-order-application/src/test/java/io/ddd4j/sample/order/app/integration/ReliableOrderEndToEndTest.java) · [MyBatis 与记录型 sender](../ddd4j-data/ddd4j-data-event-store-mybatis/src/test/java/io/ddd4j/data/event/store/mybatis/IntegrationEventRelayIT.java) · [R2DBC PostgreSQL 与 Kafka](../ddd4j-data/ddd4j-data-event-store-r2dbc/src/test/java/io/ddd4j/data/event/store/r2dbc/R2dbcIntegrationEventRelayPostgresKafkaIT.java) |

公用契约变化时，核对实际消费者和涉及的原生协议。存储变更时，观察两笔事务的提交结果及后续重放。涉及 `*IT` 时用子模块 POM
的显式入口，并从报告确认实际执行的用例。容器夹具与云端实例的结果分别记录。当前 CI
的共享头检查和基础设施用例入口见仓库工作流。 [Verify 工作流](../.github/workflows/verify.yml)

```sh
./mvnw -pl ddd4j-mq/ddd4j-mq-core,ddd4j-mq/ddd4j-mq-spring -am verify
```

### 本机 Docker Desktop 的投递测试排障

`JpaMQDeliveryStorePostgresIT` 和 `R2dbcMQDeliveryStorePostgresIT` 都由 Testcontainers 启动 PostgreSQL。若日志显示
`Could not connect to Ryuk at localhost:<port>`，检查本机 Docker Desktop 的容器端口转发。此异常发生在 PostgreSQL
测试夹具启动阶段，投递断言还未执行。

在 macOS 本机 Docker Desktop 上，可从仓库根目录用本次命令专用的 IPv4 回环地址定向复跑。Ryuk 清理和真实数据库用例继续启用。远程
Docker
使用实际的容器端口发布地址。 [Testcontainers 宿主地址配置](https://java.testcontainers.org/features/configuration/#customizing-docker-host-detection)

```sh
TESTCONTAINERS_HOST_OVERRIDE=127.0.0.1 ./mvnw \
  -pl ddd4j-data/ddd4j-data-mq-store-jpa,ddd4j-data/ddd4j-data-mq-store-r2dbc -am \
  -Dtest='JpaMQDeliveryStore*,R2dbcMQDeliveryStore*,R2dbcIntegrationEventRelayTest' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

从两个模块的 `target/surefire-reports` 确认各自的 PostgreSQL 用例实际执行，且失败、错误、跳过数均为零。
