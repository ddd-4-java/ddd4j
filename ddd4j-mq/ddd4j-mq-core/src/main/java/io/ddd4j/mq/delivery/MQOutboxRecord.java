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

package io.ddd4j.mq.delivery;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.kit.lang.StrKit;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 可持久化的 Outbox 消息快照。
 *
 * <p>该对象不绑定 JSON、数据库或 broker；存储适配器负责将其映射为自己的表结构。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MQOutboxRecord {

    /**
     * 消息标识。
     */
    private final String messageId;
    /**
     * 记录发布时使用的目标主题或地址。
     */
    private final String destination;
    /**
     * 事件写入 Outbox 时序列化的消息负载。
     */
    private final String payload;
    /**
     * 投递记录携带的消息元数据。
     */
    private final Map<String, String> headers;
    /**
     * 当前 Outbox 记录的投递状态。
     */
    private final MQOutboxStatus status;
    /**
     * 记录下次可被认领投递的时间。
     */
    private final Instant availableAt;
    /**
     * 当前对该记录持有投递租约的派发器标识。
     */
    private final String leaseOwner;
    /**
     * 当前独占投递租约的失效时间。
     */
    private final Instant leaseUntil;
    /**
     * 当前 Outbox 记录累计尝试的发送次数。
     */
    private final int attempts;
    /**
     * 上次投递失败的诊断说明。
     */
    private final String lastError;
    /**
     * 此记录成功标记为发布完成的时间。
     */
    private final Instant publishedAt;

    /**
     * 可持久化的 Outbox 消息快照。
     *
     * <p>该对象不绑定 JSON、数据库或 broker；存储适配器负责将其映射为自己的表结构。
     *
     * @param messageId   消息标识
     * @param destination 目标对象
     * @param payload     消息负载
     * @param headers     消息头集合
     * @param status      状态
     * @param availableAt 参数 availableAt
     * @param leaseOwner  字符串参数
     * @param leaseUntil  参数 leaseUntil
     * @param attempts    整型数值
     * @param lastError   末个错误
     * @param publishedAt 参数 publishedAt
     */

    @JsonCreator
    public MQOutboxRecord(@JsonProperty("messageId") String messageId,
                          @JsonProperty("destination") String destination,
                          @JsonProperty("payload") String payload,
                          @JsonProperty("headers") Map<String, String> headers,
                          @JsonProperty("status") MQOutboxStatus status,
                          @JsonProperty("availableAt") Instant availableAt,
                          @JsonProperty("leaseOwner") String leaseOwner,
                          @JsonProperty("leaseUntil") Instant leaseUntil,
                          @JsonProperty("attempts") int attempts,
                          @JsonProperty("lastError") String lastError,
                          @JsonProperty("publishedAt") Instant publishedAt) {
        if (StrKit.isBlank(messageId)) {
            throw new IllegalArgumentException("messageId must not be blank");
        }
        if (StrKit.isBlank(destination)) {
            throw new IllegalArgumentException("destination must not be blank");
        }
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(headers, "headers must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(availableAt, "availableAt must not be null");
        if (attempts < 0) {
            throw new IllegalArgumentException("attempts must not be negative");
        }
        Map<String, String> mutableHeaders = new LinkedHashMap<String, String>(headers);
        mutableHeaders.put(MQDeliveryHeaders.MESSAGE_ID, messageId);
        for (Map.Entry<String, String> header : mutableHeaders.entrySet()) {
            Objects.requireNonNull(header.getKey(), "header key must not be null");
            Objects.requireNonNull(header.getValue(), "header value must not be null");
        }
        this.messageId = messageId;
        this.destination = destination;
        this.payload = payload;
        this.headers = Collections.unmodifiableMap(mutableHeaders);
        this.status = status;
        this.availableAt = availableAt;
        this.leaseOwner = leaseOwner;
        this.leaseUntil = leaseUntil;
        this.attempts = attempts;
        this.lastError = lastError;
        this.publishedAt = publishedAt;
    }

    /**
     * 创建一条等待发布的消息。
     *
     * @param messageId   稳定消息标识
     * @param destination broker 目的地
     * @param payload     已序列化事件负载
     * @param headers     业务消息头
     * @param availableAt 首次可投递时间
     * @return 待发布记录
     */
    public static MQOutboxRecord pending(String messageId, String destination, String payload,
                                         Map<String, String> headers, Instant availableAt) {
        return new MQOutboxRecord(messageId, destination, payload, headers, MQOutboxStatus.PENDING,
                availableAt, null, null, 0, null, null);
    }

    /**
     * 获取稳定消息标识。
     *
     * @return 稳定消息标识
     */
    public String messageId() {
        return messageId;
    }

    /**
     * 获取 Broker 目的地。
     *
     * @return Broker 目的地
     */
    public String destination() {
        return destination;
    }

    /**
     * 获取已序列化事件负载。
     *
     * @return 已序列化事件负载
     */
    public String payload() {
        return payload;
    }

    /**
     * 获取不可修改的消息头快照。
     *
     * @return 不可修改的消息头快照
     */
    public Map<String, String> headers() {
        return headers;
    }

    /**
     * 获取当前投递状态。
     *
     * @return 当前投递状态
     */
    public MQOutboxStatus status() {
        return status;
    }

    /**
     * 获取下一次可投递时间。
     *
     * @return 下一次可投递时间
     */
    public Instant availableAt() {
        return availableAt;
    }

    /**
     * 获取当前租约持有者。
     *
     * @return 当前租约持有者
     */
    public String leaseOwner() {
        return leaseOwner;
    }

    /**
     * 获取当前租约截止时间。
     *
     * @return 当前租约截止时间
     */
    public Instant leaseUntil() {
        return leaseUntil;
    }

    /**
     * 获取已尝试投递次数。
     *
     * @return 已尝试投递次数
     */
    public int attempts() {
        return attempts;
    }

    /**
     * 获取最近一次投递错误。
     *
     * @return 最近一次投递错误
     */
    public String lastError() {
        return lastError;
    }

    /**
     * 获取确认发布的时间。
     *
     * @return 确认发布的时间
     */
    public Instant publishedAt() {
        return publishedAt;
    }

    /**
     * 根据<code>leaseOwner</code>、<code>leaseUntil</code>、<code>lastError</code>、<code>publishedAt</code>、<code>attempts</code>、<code>status</code>比较对象的值是否相等。
     *
     * @param o 用来比较的另一个对象，允许为空
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MQOutboxRecord)) {
            return false;
        }
        MQOutboxRecord that = (MQOutboxRecord) o;
        return attempts == that.attempts
                && messageId.equals(that.messageId)
                && destination.equals(that.destination)
                && payload.equals(that.payload)
                && headers.equals(that.headers)
                && status == that.status
                && availableAt.equals(that.availableAt)
                && Objects.equals(leaseOwner, that.leaseOwner)
                && Objects.equals(leaseUntil, that.leaseUntil)
                && Objects.equals(lastError, that.lastError)
                && Objects.equals(publishedAt, that.publishedAt);
    }

    /**
     * 计算与对象相等条件一致的哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        int result = messageId.hashCode();
        result = 31 * result + destination.hashCode();
        result = 31 * result + payload.hashCode();
        result = 31 * result + headers.hashCode();
        result = 31 * result + status.hashCode();
        result = 31 * result + availableAt.hashCode();
        result = 31 * result + Objects.hashCode(leaseOwner);
        result = 31 * result + Objects.hashCode(leaseUntil);
        result = 31 * result + attempts;
        result = 31 * result + Objects.hashCode(lastError);
        result = 31 * result + Objects.hashCode(publishedAt);
        return result;
    }

    /**
     * 生成用于调试和日志的对象描述，包含<code>messageId</code>、<code>destination</code>、<code>payload</code>、<code>headers</code>、<code>status</code>、<code>availableAt</code>。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "MQOutboxRecord[messageId=" + messageId + ", destination=" + destination
                + ", payload=" + payload + ", headers=" + headers + ", status=" + status
                + ", availableAt=" + availableAt + ", leaseOwner=" + leaseOwner
                + ", leaseUntil=" + leaseUntil + ", attempts=" + attempts
                + ", lastError=" + lastError + ", publishedAt=" + publishedAt + ']';
    }

    /**
     * 获取稳定消息标识。
     *
     * @return 稳定消息标识
     */
    public String getMessageId() {
        return messageId;
    }

    /**
     * 获取 Broker 目的地。
     *
     * @return Broker 目的地
     */
    public String getDestination() {
        return destination;
    }

    /**
     * 获取已序列化事件负载。
     *
     * @return 已序列化事件负载
     */
    public String getPayload() {
        return payload;
    }

    /**
     * 获取不可修改的消息头快照。
     *
     * @return 不可修改的消息头快照
     */
    public Map<String, String> getHeaders() {
        return headers;
    }

    /**
     * 获取当前投递状态。
     *
     * @return 当前投递状态
     */
    public MQOutboxStatus getStatus() {
        return status;
    }

    /**
     * 获取下一次可投递时间。
     *
     * @return 下一次可投递时间
     */
    public Instant getAvailableAt() {
        return availableAt;
    }

    /**
     * 获取当前租约持有者。
     *
     * @return 当前租约持有者
     */
    public String getLeaseOwner() {
        return leaseOwner;
    }

    /**
     * 获取当前租约截止时间。
     *
     * @return 当前租约截止时间
     */
    public Instant getLeaseUntil() {
        return leaseUntil;
    }

    /**
     * 获取已尝试投递次数。
     *
     * @return 已尝试投递次数
     */
    public int getAttempts() {
        return attempts;
    }

    /**
     * 获取最近一次投递错误。
     *
     * @return 最近一次投递错误
     */
    public String getLastError() {
        return lastError;
    }

    /**
     * 获取确认发布的时间。
     *
     * @return 确认发布的时间
     */
    public Instant getPublishedAt() {
        return publishedAt;
    }
}
