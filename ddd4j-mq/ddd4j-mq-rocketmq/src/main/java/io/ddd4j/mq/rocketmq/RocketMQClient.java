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
package io.ddd4j.mq.rocketmq;

import io.ddd4j.kit.lang.StrKit;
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
import org.apache.rocketmq.acl.common.AclClientRPCHook;
import org.apache.rocketmq.acl.common.SessionCredentials;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.MessageQueueSelector;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * RocketMQ 客户端实现（对齐 base-mq RocketClient，纯 Java 零 Spring 依赖）。
 *
 * <p>命名 {@code RocketMQClient}。
 *
 * <p>双构造：
 * <ul>
 *   <li>{@link #RocketMQClient(DefaultMQProducer)} —— 注入已初始化的原生 producer（runtime 自动装配用）</li>
 *   <li>{@link #RocketMQClient(RocketMQProperties)} —— 自行根据 properties 构造 producer（lazy）</li>
 * </ul>
 *
 * <p>借鉴 Kafka：
 * <ul>
 *   <li>partition key：producer 按 {@link MessageQueueSelector} 路由，同 key 进同 queue 保证顺序</li>
 *   <li>producer send 异步 callback（非阻塞发送）</li>
 *   <li>tag 过滤走 RocketMQ 原生 subscribe 表达式（{@code tagA || tagB}），应用层 TagMatcher 兜底 excludes</li>
 * </ul>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### DDD4J-MQ : rocketMQClient ###")
public class RocketMQClient implements MQClient {

    /**
     * 按 partition key 哈希选 MessageQueue（同 key 必进同 queue）。
     */
    private static final MessageQueueSelector SELECTOR_BY_KEY = (mqs, msg, arg) -> {
        String key = Objects.toString(arg, "");
        int index = Math.abs(key.hashCode()) % mqs.size();
        return mqs.get(index);
    };
    /**
     * 懒构造使用的配置（构造方法 2 传入）
     */
    private final RocketMQProperties properties;
    /**
     * 协调消息客户端启动、初始化和关闭的生命周期。
     */
    private final MQClientLifecycle lifecycle = new MQClientLifecycle();
    /**
     * 组件的启动状态和启动失败诊断信息。
     */
    private final MQStartupStatus startupStatus = new MQStartupStatus("rocket");
    /**
     * 已注入或懒构造的 RocketMQ producer
     */
    private volatile DefaultMQProducer producer;
    /**
     * 异步发送回调（可为 null，则用内置兜底）。
     */
    private SendCallback callback;

    /**
     * 构造方法 1：注入原生 producer（runtime 自动装配用）。
     *
     * @param producer 已初始化的原生生产者，不可为空
     */
    public RocketMQClient(DefaultMQProducer producer) {
        this.producer = Objects.requireNonNull(producer, "RocketMQ Producer is required");
        this.properties = null;
    }

    /**
     * 构造方法 1'：注入原生 producer + 异步发送回调。
     *
     * @param producer 已初始化的原生生产者，不可为空
     * @param callback 异步发送回调，可为空（为空时仅记录发送结果日志）
     */
    public RocketMQClient(DefaultMQProducer producer, SendCallback callback) {
        this.producer = Objects.requireNonNull(producer, "RocketMQ Producer is required");
        this.properties = null;
        this.callback = callback;
    }

    /**
     * 构造方法 2：自行根据 properties 构造 producer（lazy）。
     *
     * @param properties 驱动懒构造的配置，不可为空
     */
    public RocketMQClient(RocketMQProperties properties) {
        this.producer = null;
        this.properties = Objects.requireNonNull(properties, "RocketMQ Properties is required");
    }

    /**
     * 构造方法 2'：自行根据 properties 构造 producer + 异步发送回调（lazy）。
     *
     * @param properties 驱动懒构造的配置，不可为空
     * @param callback   异步发送回调，可为空（为空时仅记录发送结果日志）
     */
    public RocketMQClient(RocketMQProperties properties, SendCallback callback) {
        this.producer = null;
        this.properties = Objects.requireNonNull(properties, "RocketMQ Properties is required");
        this.callback = callback;
    }

    // ========================= 生产者 =========================

    /**
     * 优先从原生消息的标准头读取消息标识，缺少时回退到兼容头。
     *
     * @param message 当前接收的原生代理消息
     * @return 用于后续消费确认的业务消息标识，头均缺失时为空
     */
    static String messageId(MessageExt message) {
        String messageId = message.getUserProperty(MessageHeaders.HEADER_MESSAGE_ID);
        return StrKit.isNotEmpty(messageId)
                ? messageId
                : message.getUserProperty(MessageHeaders.LEGACY_HEADER_MESSAGE_ID);
    }

    /**
     * 将原生消息的关联标识和因果标识恢复到领域消息。
     *
     * @param message 当前接收的原生代理消息
     * @param event   当前发布或待补齐元数据的 DDD4J 消息事件
     */
    static void restoreCausality(MessageExt message, MQEvent event) {
        String correlationId = message.getUserProperty(MQDeliveryHeaders.CORRELATION_ID);
        if (StrKit.isNotEmpty(correlationId)) {
            event.setCorrelationId(correlationId);
        }
        String causationId = message.getUserProperty(MQDeliveryHeaders.CAUSATION_ID);
        if (StrKit.isNotEmpty(causationId)) {
            event.setCausationId(causationId);
        }
    }

    /**
     * 返回此消息适配器在 DDD4J 中登记的实现名。
     *
     * @return 实际返回<code>"rocket"</code>，供调用方取得当前值
     */
    @Override
    public String impl() {
        return "rocket";
    }

    /**
     * Broker 默认拼接符（各 broker 决定，建议子类覆写）。
     *
     * @return 实际返回<code>"_"</code>，供调用方取得当前值
     */
    @Override
    public String defaultConcat() {
        return "_";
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
     * 准备消息生产者并返回可发布事件的入口。
     *
     * <p>RocketMQ 实现调用 <code>this.properties.getUsername()</code>。</p>
     *
     * @param mqProperties 本次生产或订阅使用的消息客户端公共配置
     * @return 此实现返回<code>null</code>
     */
    @Override
    public Consumer<MQEvent> initProducer(MQProperties mqProperties) {
        try {
            if (Objects.isNull(producer) && Objects.nonNull(this.properties)) {
                DefaultMQProducer p;
                String username = this.properties.getUsername();
                String password = this.properties.getPassword();
                if (StrKit.isNotEmpty(username) && StrKit.isNotEmpty(password)) {
                    p = new DefaultMQProducer(this.properties.getProducerGroup(),
                            new AclClientRPCHook(new SessionCredentials(username, password)));
                } else {
                    p = new DefaultMQProducer(this.properties.getProducerGroup());
                }
                if (StrKit.isNotEmpty(this.properties.getNameServer())) {
                    p.setNamesrvAddr(this.properties.getNameServer());
                }
                // 自建 producer 路径补齐配置：send 超时与 invokeSync 预算（含建连耗时，见
                // RocketMQProperties#mqClientApiTimeoutMillis 注释），否则回落上游默认值
                p.setSendMsgTimeout(this.properties.getSendMsgTimeoutMillis());
                p.setMqClientApiTimeout(this.properties.getMqClientApiTimeoutMillis());
                p.start();
                this.producer = p;
                lifecycle.register("rocket-producer", p::shutdown);
                log.info("Init RocketMQ producer with {}", this.properties);
            }
            DefaultMQProducer finalProducer = this.producer;
            return event -> {
                String payload = serialization().serialize(event);
                String topic = resolveTopic(namespace(event, mqProperties), event.getTopic(), null, concat(event));
                String tag = Objects.isNull(event.getTag()) ? "" : event.getTag();
                try {
                    Message msg = new Message(topic, tag, payload.getBytes(StandardCharsets.UTF_8));
                    // tag header 与 broker 端 selector property name 一致（无 .，合法标识符）
                    if (Objects.nonNull(event.getTag())) {
                        msg.putUserProperty(tagHeaderKey(), event.getTag());
                    }
                    if (Objects.nonNull(event.getTenantId())) {
                        msg.putUserProperty("ddd4jTenantId", event.getTenantId());
                    }
                    for (Map.Entry<String, String> header : event.headerMap().entrySet()) {
                        msg.putUserProperty(header.getKey(), header.getValue());
                    }
                    String key = partitionKey(event);
                    org.apache.rocketmq.client.producer.SendResult sendResult;
                    if (StrKit.isEmpty(key)) {
                        sendResult = finalProducer.send(msg);
                    } else {
                        // 同 key 进同 queue：MessageQueueSelector 按 key 哈希选 queue，保证顺序
                        sendResult = finalProducer.send(msg, SELECTOR_BY_KEY, key);
                    }
                    if (Objects.nonNull(callback)) {
                        callback.onSuccess(sendResult);
                    }
                    log.info("Publish MQ [{}]: {}", topic, payload);
                } catch (Exception e) {
                    log.error("Publish MQ [{}]: {} failed!", topic, payload, e);
                    if (Objects.nonNull(callback)) {
                        callback.onException(e);
                    }
                    throw new IllegalStateException("Publish RocketMQ event failed: " + event.getMsgId(), e);
                }
            };
        } catch (MQClientException e) {
            log.error("Init RocketMQ producer failed", e);
            return null;
        }
    }

    /**
     * 根据 {@link PartitionKeyStrategy} 枚举计算 partition key（仿 KafkaMQClient）。
     * <p>RocketMQ 借 {@link MessageQueueSelector} 保证同 key 进同 MessageQueue → 同 tag / 同租户消息严格顺序。
     * <p>TAG_TENANT/TAG/TENANT 三种复用父类默认行为；NONE 返回 null；
     * CUSTOM 时应由子类覆写 {@link #partitionKey(MQEvent)} 自定义。
     *
     * @param event 决定消息路由的发布事件
     * @return 发送消息时使用的路由键
     */
    @Override
    public String partitionKey(MQEvent event) {
        if (Objects.isNull(properties)) {
            return MQClient.super.partitionKey(event);  // 双构造 1：注入 producer 时走父类默认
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
     * 为监听器建立消息消费所需的订阅和客户端资源。
     *
     * <p>RocketMQ 实现调用 <code>this.properties.newConsumer(listener.getGroup())</code>。</p>
     *
     * @param listener     监听器定义
     * @param mqProperties 本次生产或订阅使用的消息客户端公共配置
     * @return 此实现返回<code>true</code>
     * @throws Exception 当前框架、存储或底层客户端无法完成此操作时
     */
    @Override
    public boolean initConsumer(MQListener listener, MQProperties mqProperties) throws Exception {
        DefaultMQPushConsumer consumer;
        if (Objects.nonNull(this.properties)) {
            consumer = this.properties.newConsumer(listener.getGroup());
            String username = this.properties.getUsername();
            String password = this.properties.getPassword();
            if (StrKit.isNotEmpty(username) && StrKit.isNotEmpty(password)) {
                consumer = new DefaultMQPushConsumer(listener.getGroup(),
                        new AclClientRPCHook(new SessionCredentials(username, password)));
                if (StrKit.isNotEmpty(this.properties.getNameServer())) {
                    consumer.setNamesrvAddr(this.properties.getNameServer());
                }
                // ACL 分支重新 new 了 consumer，需重新应用 invokeSync 预算（含建连耗时）
                consumer.setMqClientApiTimeout(this.properties.getMqClientApiTimeoutMillis());
            }
        } else {
            consumer = new DefaultMQPushConsumer(listener.getGroup());
        }
        // broker 端 tag 过滤：RocketMQ 原生 subscribe(topic, tagExpression) 由 broker 端按表达式过滤；
        // 仅当 tags 含纯正向 include 时下发精确表达式（tagA || tagB），否则回退 * + 应用层 TagMatcher 兜底。
        Set<String> includes = TagMatcher.findIncludes(listener.getTags());
        String subscription = includes.isEmpty() ? "*"
                : includes.stream().collect(Collectors.joining(" || "));
        String topic = resolveTopic(namespace(listener.getNamespace(), mqProperties),
                listener.getTopic(), null, concat(null));
        consumer.subscribe(topic, subscription);
        consumer.registerMessageListener((MessageListenerConcurrently) (messageExts, context) -> {
            for (MessageExt messageExt : messageExts) {
                String payload = new String(messageExt.getBody(), StandardCharsets.UTF_8);
                MQEvent event;
                try {
                    event = serialization().deserialize(payload, listener.payloadType());
                } catch (Throwable ex) {
                    log.error("Consume MQ [{}] deserialize failed: {}", listener.getRouteExpression(this.defaultConcat()), payload, ex);
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
                if (Objects.isNull(event)) {
                    log.warn("Consume MQ [{}] failed: the mqEvent is null", listener.getRouteExpression(this.defaultConcat()));
                    continue;
                }
                String messageId = messageId(messageExt);
                if (StrKit.isNotEmpty(messageId)) {
                    event.setMsgId(messageId);
                } else if (StrKit.isEmpty(event.getMsgId()) && StrKit.isNotEmpty(messageExt.getMsgId())) {
                    event.setMsgId(messageExt.getMsgId());
                }
                restoreCausality(messageExt, event);
                // 若 subscribe 没做精确过滤（含 excludes/通配），在应用层再用 TagMatcher 兜底
                if (includes.isEmpty() && !TagMatcher.match(event.getTag(), listener.getTags())) {
                    continue;
                }
                RocketAcknowledgment ack = new RocketAcknowledgment(messageExt);
                try {
                    consume(listener, event, ack);
                    if (ack.shouldReconsume()) {
                        return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                    }
                    if (!ack.isAcknowledged()) {
                        // RocketMQ 无显式单条 ack，consume 正常返回即视为消费成功
                    }
                } catch (Throwable ex) {
                    log.error("Consume MQ [{}] failed: {}", listener.getRouteExpression(this.defaultConcat()),
                            serialization().serialize(event), ex);
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        log.info("Listen MQ [{}]: topic={}, tags={}", impl(), topic, subscription);
        consumer.start();
        lifecycle.register("rocket-consumer-" + listener.getGroup(), consumer::shutdown);
        return true;
    }

    // ========================= 消费者 =========================

    /**
     * 释放消息客户端拥有的运行资源，并在退出时登记组件已停止。
     */
    @Override
    public void close() {
        try {
            lifecycle.close();
        } finally {
            startupStatus.stopped();
        }
    }

    /**
     * 异步发送回调（统一收口，不阻塞 producer.send()）。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class SendLogCallback implements SendCallback {

        /**
         * 消息投递或订阅的主题。
         */
        private final String topic;
        /**
         * 消息转移或发送时使用的序列化负载。
         */
        private final String payload;

        /**
         * 用给定值初始化 <code>SendLogCallback</code> 实例。
         *
         * @param topic   消息投递或订阅的主题
         * @param payload <code>payload</code> 字段
         */
        SendLogCallback(String topic, String payload) {
            this.topic = topic;
            this.payload = payload;
        }

        /**
         * 记录 RocketMQ 原生发布结果用于跟踪发送。
         *
         * @param sendResult RocketMQ 返回的原生发布结果
         */
        @Override
        public void onSuccess(org.apache.rocketmq.client.producer.SendResult sendResult) {
            if (log.isDebugEnabled()) {
                log.debug("RocketMQ send success: topic={}, msgId={}", topic, sendResult.getMsgId());
            }
        }

        /**
         * 记录 RocketMQ 发布失败及相关诊断信息。
         *
         * @param e 发送失败时代理回调附带的异常
         */
        @Override
        public void onException(Throwable e) {
            log.error("RocketMQ send failed: topic={}, payload={}", topic, payload, e);
        }
    }
}
