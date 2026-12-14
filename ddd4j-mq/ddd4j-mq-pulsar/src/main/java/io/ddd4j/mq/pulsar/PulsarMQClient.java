/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.mq.pulsar;

import io.ddd4j.mq.MQClient;
import io.ddd4j.mq.MQProperties;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.lifecycle.MQClientLifecycle;
import io.ddd4j.mq.lifecycle.MQStartupStatus;
import io.ddd4j.mq.listener.MQListener;
import io.ddd4j.mq.message.MessageHeaders;
import io.ddd4j.mq.util.TagMatcher;
import lombok.extern.slf4j.Slf4j;
import org.apache.pulsar.client.api.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Apache Pulsar 客户端实现（纯 Java，零 Spring 依赖）。
 *
 * <p>主线只有 {@link #initProducer} 与 {@link #initConsumer}，核心业务逻辑全部内联。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### DDD4J-MQ : PulsarMQClient ###")
public class PulsarMQClient implements MQClient {

    /**
     * 当前消息代理客户端使用的连接和订阅配置。
     */
    private final PulsarProperties properties;
    /**
     * 当前适配器已建立的原生消费者。
     */
    private final List<org.apache.pulsar.client.api.Consumer<?>> consumers = new CopyOnWriteArrayList<>();
    /**
     * 按主题管理的 Pulsar 原生生产者。
     */
    private final ConcurrentMap<String, Producer<byte[]>> producers = new ConcurrentHashMap<>();
    /**
     * 协调消息客户端启动、初始化和关闭的生命周期。
     */
    private final MQClientLifecycle lifecycle = new MQClientLifecycle();
    /**
     * 组件的启动状态和启动失败诊断信息。
     */
    private final MQStartupStatus startupStatus = new MQStartupStatus("pulsar");
    /**
     * 建立 Pulsar 生产者和消费者的原生客户端。
     */
    private PulsarClient client;

    /**
     * 构造 1：传入配置，{@link #initProducer} 中通过 PulsarClient.builder().build() 创建原生客户端。
     *
     * @param properties Pulsar 配置
     */
    public PulsarMQClient(PulsarProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.client = null;
    }

    /**
     * 构造 2：注入已初始化的原生 Pulsar 客户端（用于 runtime 集成自动注入）。
     * 物理 topic 仍来自 {@link PulsarProperties#physicalTopic}，因此同时接受 properties。
     *
     * @param client     原生 PulsarClient
     * @param properties Pulsar 配置（topic 命名空间、订阅名等）
     */
    public PulsarMQClient(org.apache.pulsar.client.api.PulsarClient client, PulsarProperties properties) {
        this.client = client;
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    /**
     * 将原生 Pulsar 消息标识转换为文本。
     *
     * @param id 原生代理提供的消息标识
     * @return 消息标识文本，原生值为空时返回空
     */
    private static String messageIdString(MessageId id) {
        return Objects.isNull(id) ? null : id.toString();
    }

    /**
     * 优先读取 ddd4j 标准消息 ID，兼容旧键，最后回退到 Pulsar 投递 ID。
     *
     * @param message 收到的原生 Pulsar 消息
     * @return 用于消费确认或日志记录的消息标识
     */
    static String messageId(Message<?> message) {
        String messageId = message.getProperty(MessageHeaders.HEADER_MESSAGE_ID);
        if (Objects.isNull(messageId)) {
            messageId = message.getProperty(MessageHeaders.LEGACY_HEADER_MESSAGE_ID);
        }
        return Objects.nonNull(messageId) ? messageId : messageIdString(message.getMessageId());
    }

    /**
     * 关闭原生消费者，并处理原生客户端抛出的异常。
     *
     * @param consumer 本次操作涉及的原生消费者
     */
    private static void closeConsumer(org.apache.pulsar.client.api.Consumer<?> consumer) {
        try {
            consumer.close();
        } catch (Exception exception) {
            throw new IllegalStateException("Close Pulsar consumer failed", exception);
        }
    }

    /**
     * 关闭原生生产者，并处理原生客户端抛出的异常。
     *
     * @param producer 本次操作涉及的原生生产者
     */
    private static void closeProducer(Producer<byte[]> producer) {
        try {
            producer.flush();
            producer.close();
        } catch (Exception exception) {
            throw new IllegalStateException("Close Pulsar producer failed", exception);
        }
    }

    /**
     * 关闭 Pulsar 客户端，并处理原生客户端抛出的异常。
     *
     * @param client 建立 Pulsar 生产者和消费者的原生客户端
     */
    private static void closePulsarClient(PulsarClient client) {
        try {
            client.close();
        } catch (Exception exception) {
            throw new IllegalStateException("Close Pulsar client failed", exception);
        }
    }

    // ========================= 生产者 =========================

    /**
     * 返回此消息适配器在 DDD4J 中登记的实现名。
     *
     * @return 实际返回<code>"pulsar"</code>，供调用方取得当前值
     */
    @Override
    public String impl() {
        return "pulsar";
    }

    /**
     * 返回管理连接、生产者和消费者资源的生命周期对象。
     *
     * @return 当前消息适配器用于登记和关闭资源的生命周期对象
     */
    @Override
    public MQClientLifecycle lifecycle() {
        return lifecycle;
    }

    // ========================= 消费者 =========================

    /**
     * 返回消息客户端当前记录的启动状态。
     *
     * @return 当前消息适配器记录的启动状态
     */
    @Override
    public MQStartupStatus startupStatus() {
        return startupStatus;
    }

    /**
     * 仿照 {@code KafkaMQClient}：根据 {@link io.ddd4j.mq.MQProperties#getPartitionKeyStrategy()}
     * 计算 Pulsar 消息 routing key，保证同 key 进同 partition（顺序投递）。
     *
     * <p>Pulsar 在 {@code Key_Shared} 订阅下按此 key 做哈希路由；生产端通过
     * {@code TypedMessageBuilder.key(...)} 写入。
     *
     * <ul>
     *   <li>NONE → {@code null}（轮询，无顺序保证）</li>
     *   <li>TAG → event.tag</li>
     *   <li>TENANT → event.tenantId</li>
     *   <li>TAG_TENANT → 复用父类 {@code tag|tenant} 复合 key（默认）</li>
     *   <li>CUSTOM → 父类默认（占位：子类自行覆写）</li>
     * </ul>
     *
     * @param event 决定消息路由的发布事件
     * @return 用于 Pulsar 消息路由的键
     */
    @Override
    public String partitionKey(MQEvent event) {
        if (Objects.isNull(properties)) {
            return MQClient.super.partitionKey(event);  // 双构造 2：注入 client 时走父类默认
        }
        switch (properties.getPartitionKeyStrategy()) {
            case NONE:
                return null;
            case TAG:
                return Objects.nonNull(event) ? event.getTag() : null;
            case TENANT:
                return Objects.nonNull(event) ? event.getTenantId() : null;
            case TAG_TENANT:
            case CUSTOM:
            default:
                return MQClient.super.partitionKey(event);  // 占位：子类应自己覆写
        }
    }

    /**
     * 准备消息生产者并返回可发布事件的入口。
     *
     * <p>此实现调用 <code>properties.client()</code>。</p>
     *
     * @param mqProperties 本次生产或订阅使用的消息客户端公共配置
     * @return 接收待发布事件的函数
     */
    @Override
    public Consumer<MQEvent> initProducer(MQProperties mqProperties) {
        try {
            if (Objects.isNull(this.client)) {
                this.client = properties.client();
                PulsarClient ownedClient = this.client;
                lifecycle.register("pulsar-client", () -> closePulsarClient(ownedClient));
            }
            return event -> {
                try {
                    String topic = event.getTopic();
                    String tag = event.getTag();
                    // 消费者订阅逻辑 topic；tag 通过消息属性过滤。
                    String physical = properties.physicalTopic(topic, null);
                    Producer<byte[]> p = producer(physical);
                    TypedMessageBuilder<byte[]> builder = p.newMessage()
                            .value(serialization().serialize(event).toString().getBytes(StandardCharsets.UTF_8))
                            .property(MessageHeaders.HEADER_DESTINATION_TOPIC, topic);
                    String routingKey = partitionKey(event);
                    if (Objects.nonNull(routingKey)) {
                        builder.key(routingKey); // Pulsar partition routing：同 key 进同 partition
                    }
                    for (Map.Entry<String, String> header : event.headerMap().entrySet()) {
                        builder.property(header.getKey(), header.getValue());
                    }
                    if (Objects.nonNull(event.getTenantId())) {
                        builder.property(MessageHeaders.HEADER_TENANT_ID, event.getTenantId());
                    }
                    if (Objects.nonNull(tag)) {
                        builder.property(tagHeaderKey(), tag);
                    }
                    // Outbox 只有在 Pulsar broker 确认后才能标记发布成功。
                    // 用 properties.operationTimeoutMs 作 wait 超时，避免 broker 卡顿时无限阻塞。
                    builder.sendAsync().get(properties.getOperationTimeoutMs(), TimeUnit.MILLISECONDS);
                    logger().info("Publish MQ [{}]: {}", physical, serialization().serialize(event));
                } catch (Exception ex) {
                    throw new IllegalStateException("Publish Pulsar event failed", ex);
                }
            };
        } catch (Exception ex) {
            throw new IllegalStateException("Init Pulsar producer failed", ex);
        }
    }

    // ========================= 关闭 =========================

    /**
     * 查找指定主题的原生 Pulsar 生产者，缺少时创建。
     *
     * @param topic 要发布、订阅或取消订阅的代理主题
     * @return 可向指定主题发布的生产者
     * @throws Exception 原生代理或客户端操作失败
     */
    private Producer<byte[]> producer(String topic) throws Exception {
        return producers.computeIfAbsent(topic, t -> {
            try {
                Producer<byte[]> producer = client.newProducer(Schema.BYTES)
                        .topic(t)
                        .batchingMaxPublishDelay(10, TimeUnit.MILLISECONDS)
                        .create();
                lifecycle.register("pulsar-producer-" + t, () -> closeProducer(producer));
                return producer;
            } catch (Exception ex) {
                throw new IllegalStateException("Create Pulsar producer failed: " + t, ex);
            }
        });
    }

    /**
     * 为监听器建立消息消费所需的订阅和客户端资源。
     *
     * <p>此实现调用 <code>listener.getTopic()</code>。</p>
     *
     * @param listener     监听器定义
     * @param mqProperties 本次生产或订阅使用的消息客户端公共配置
     * @return 此实现返回<code>true</code>
     * @throws Exception 当前框架、存储或底层客户端无法完成此操作时
     */
    @Override
    public boolean initConsumer(MQListener listener, MQProperties mqProperties) throws Exception {
        Objects.requireNonNull(listener, "listener");
        // Pulsar 物理 topic 用 tenant/namespace/topic 拼接，不含 tag（tag 作为 property 写入并应用层过滤）
        String topic = properties.physicalTopic(
                Objects.nonNull(listener.getTopic()) ? listener.getTopic() : "ddd4j.default.topic", null);
        String subscriptionName = properties.getSubscriptionName() + "-" + listener.getRouteExpression(this.defaultConcat());
        org.apache.pulsar.client.api.Consumer<byte[]> consumer = client.newConsumer(Schema.BYTES)
                .topic(topic)
                .subscriptionName(subscriptionName)
                .subscriptionType(SubscriptionType.valueOf(properties.getSubscriptionType()))
                .negativeAckRedeliveryDelay(properties.getNegativeAckRedeliveryDelayMs(), TimeUnit.MILLISECONDS)
                .messageListener((c, msg) -> {
                    try {
                        String tag = msg.getProperty(tagHeaderKey());
                        if (!TagMatcher.match(tag, listener.getTags())) {
                            ((org.apache.pulsar.client.api.Consumer) c).acknowledge(msg);
                            return;
                        }
                        String messageId = messageId(msg);
                        String payload = new String(msg.getValue(), StandardCharsets.UTF_8);
                        MQEvent event = serialization().deserialize(payload, listener.payloadType());
                        if (Objects.isNull(event)) {
                            logger().warn("Consume MQ [{}] failed: the mqEvent is null", listener.getRouteExpression(this.defaultConcat()));
                            ((org.apache.pulsar.client.api.Consumer) c).acknowledge(msg);
                            return;
                        }
                        if (Objects.nonNull(tag)) {
                            event.setTag(tag);
                        }
                        if (Objects.nonNull(messageId)) {
                            event.setMsgId(messageId);
                        }
                        String correlationId = msg.getProperty(MQDeliveryHeaders.CORRELATION_ID);
                        if (Objects.nonNull(correlationId)) {
                            event.setCorrelationId(correlationId);
                        }
                        String causationId = msg.getProperty(MQDeliveryHeaders.CAUSATION_ID);
                        if (Objects.nonNull(causationId)) {
                            event.setCausationId(causationId);
                        }
                        PulsarAcknowledgment ack = new PulsarAcknowledgment(c, msg, messageId, event.getCorrelationId());
                        try {
                            consume(listener, event, ack);
                            if (!ack.isAcknowledged()) {
                                ack.ackSingle();
                            }
                        } catch (Throwable ex) {
                            logger().error("Consume MQ [{}] failed", listener.getRouteExpression(this.defaultConcat()), ex);
                            try {
                                ((org.apache.pulsar.client.api.Consumer) c).negativeAcknowledge(msg);
                            } catch (Exception ignore) {
                            }
                        }
                    } catch (Throwable ex) {
                        logger().error("Consume MQ [{}] failed", listener.getRouteExpression(this.defaultConcat()), ex);
                        try {
                            ((org.apache.pulsar.client.api.Consumer) c).negativeAcknowledge(msg);
                        } catch (Exception ignore) {
                        }
                    }
                })
                .subscribe();
        consumers.add(consumer);
        lifecycle.register("pulsar-consumer-" + subscriptionName, () -> closeConsumer(consumer));
        return true;
    }

    /**
     * 提供生命周期启动回调，当前实现的客户端在初始化阶段启动，此处无额外操作。
     */
    @Override
    public void start() {
        // Pulsar consumer 在 .subscribe() 时已启动
    }

    /**
     * 释放消息客户端拥有的运行资源，并在退出时登记组件已停止。
     */
    @Override
    public void close() {
        try {
            lifecycle.close();
        } finally {
            consumers.clear();
            producers.clear();
            startupStatus.stopped();
        }
    }
}
