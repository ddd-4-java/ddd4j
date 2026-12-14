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
import io.ddd4j.mq.MQProperties;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.producer.DefaultMQProducer;

/**
 * RocketMQ adapter configuration.
 *
 * <p>{@link RocketMQProperties} extends {@link MQProperties} —— 复用通用字段（namespace / defaultTopic /
 * autoAck / persist / retries / username / password / producerGroup 等），仅声明 RocketMQ 专属字段。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RocketMQProperties extends MQProperties {

    /**
     * NameServer 地址（例：{@code localhost:9876} 或 {@code 192.168.1.1:9876;192.168.1.2:9876}）。
     */
    private String nameServer = "localhost:9876";
    /**
     * 消费者组名前缀（每个 listener 的 group 回落到 {@code consumerGroupPrefix + method}）。
     */
    private String consumerGroupPrefix = "ddd4j";
    /**
     * 生产者是否自动启动。
     */
    private boolean autoStartProducer = true;
    /**
     * 消费者是否自动启动。
     */
    private boolean autoStartConsumers = true;
    /**
     * 发送消息超时（ms）。publish 会阻塞至 broker ack 或此超时后抛
     * {@code RemotingTooMuchRequestException} 让上层 Outbox 重试，避免 broker 卡顿时无限阻塞。
     * 默认 10s 与 RocketMQ 客户端默认一致。
     */
    private int sendMsgTimeoutMillis = 10_000;
    /**
     * 客户端同步 API 超时（ms）。rocketmq-client 5.x 的 {@code invokeSync} 预算包含 TCP 建连耗时
     * （{@code NettyRemotingClient#invokeSync} 先 {@code getAndCreateChannel} 建连，再按剩余时间等待响应），
     * 而经容器端口映射 / 代理 / VPN 的冷建连实测可达 7~17 秒；上游默认 3s 会在建连阶段就耗尽预算，
     * 抛出 {@code RemotingTimeoutException}（此时请求尚未发出）。且 5.5.0 起该异常会在
     * {@code MQClientInstance#updateTopicRouteInfoFromNameServer} 被包装为 {@code IllegalStateException}
     * 硬失败，直接中断 consumer 启动。默认放大到 30s 以吞下冷建连。
     */
    private int mqClientApiTimeoutMillis = 30_000;

    /**
     * 构造 RocketMQ 配置（各字段带默认值，可经配置绑定覆盖）。
     */
    public RocketMQProperties() {
    }

    /**
     * 基于本配置创建原生生产者（含 nameServer）。
     *
     * @return 已应用 nameServer / 发送超时 / API 超时的原生生产者（未 start）
     */
    public DefaultMQProducer newProducer() {
        DefaultMQProducer producer = new DefaultMQProducer(getProducerGroup());
        if (StrKit.isNotEmpty(nameServer)) {
            producer.setNamesrvAddr(nameServer);
        }
        producer.setSendMsgTimeout(sendMsgTimeoutMillis);
        producer.setMqClientApiTimeout(mqClientApiTimeoutMillis);
        return producer;
    }

    /**
     * 基于本配置创建原生消费者（含 nameServer）。
     *
     * @param group 消费者组名
     * @return 已应用 nameServer / API 超时的原生消费者（未 start）
     */
    public DefaultMQPushConsumer newConsumer(String group) {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group);
        if (StrKit.isNotEmpty(nameServer)) {
            consumer.setNamesrvAddr(nameServer);
        }
        consumer.setMqClientApiTimeout(mqClientApiTimeoutMillis);
        return consumer;
    }
}
