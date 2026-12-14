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
package io.ddd4j.mq.integration;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityId;
import io.ddd4j.core.ddd.event.EventId;
import io.ddd4j.kit.lang.StrKit;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * 跨进程或跨 Bounded Context 的版本化集成事件信封。
 *
 * <p>公开事件类型与 schemaVersion 独立于 Java 类名，载荷使用 JSON，避免把领域模型
 * 的序列化结构直接当成长期稳定的集成协议。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class IntegrationEventEnvelope implements Serializable {

    /**
     * Java 序列化兼容标识。
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 稳定且全局唯一的事件标识。
     */
    private final String eventId;
    /**
     * 独立于 Java 类名的公开事件类型。
     */
    private final String eventType;
    /**
     * 公开载荷协议版本。
     */
    private final int schemaVersion;
    /**
     * 来源聚合类型。
     */
    private final String aggregateType;
    /**
     * 来源聚合业务标识。
     */
    private final String aggregateId;
    /**
     * 来源聚合版本，未知时为空。
     */
    private final Long aggregateVersion;
    /**
     * 可选租户标识。
     */
    private final String tenantId;
    /**
     * 领域事实发生时间。
     */
    private final Instant occurredAt;
    /**
     * 可选关联标识。
     */
    private final String correlationId;
    /**
     * 可选直接因果标识。
     */
    private final String causationId;
    /**
     * 不可变 JSON 业务载荷。
     */
    private final JsonNode payload;

    /**
     * 创建并校验不可变集成事件信封。
     *
     * @param eventId          稳定事件标识
     * @param eventType        公开事件类型
     * @param schemaVersion    公开协议版本
     * @param aggregateType    来源聚合类型
     * @param aggregateId      来源聚合标识
     * @param aggregateVersion 来源聚合版本
     * @param tenantId         租户标识
     * @param occurredAt       事实发生时间
     * @param correlationId    关联标识
     * @param causationId      因果标识
     * @param payload          JSON 业务载荷
     */
    @JsonCreator
    private IntegrationEventEnvelope(@JsonProperty("eventId") String eventId,
                                     @JsonProperty("eventType") String eventType,
                                     @JsonProperty("schemaVersion") int schemaVersion,
                                     @JsonProperty("aggregateType") String aggregateType,
                                     @JsonProperty("aggregateId") String aggregateId,
                                     @JsonProperty("aggregateVersion") Long aggregateVersion,
                                     @JsonProperty("tenantId") String tenantId,
                                     @JsonProperty("occurredAt") Instant occurredAt,
                                     @JsonProperty("correlationId") String correlationId,
                                     @JsonProperty("causationId") String causationId,
                                     @JsonProperty("payload") JsonNode payload) {
        this.eventId = requireText(eventId, "eventId");
        this.eventType = requireText(eventType, "eventType");
        if (schemaVersion < 1) {
            throw new IllegalArgumentException("schemaVersion must be positive");
        }
        this.schemaVersion = schemaVersion;
        this.aggregateType = requireText(aggregateType, "aggregateType");
        this.aggregateId = requireText(aggregateId, "aggregateId");
        this.aggregateVersion = aggregateVersion;
        if (Objects.nonNull(aggregateVersion) && aggregateVersion < 0) {
            throw new IllegalArgumentException("aggregateVersion must not be negative");
        }
        this.tenantId = optionalText(tenantId, "tenantId");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        this.correlationId = optionalText(correlationId, "correlationId");
        this.causationId = optionalText(causationId, "causationId");
        this.payload = Objects.requireNonNull(payload, "payload must not be null").deepCopy();
    }

    /**
     * 创建集成事件构建器。
     *
     * @return 新的构建器
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 校验集成事件的必填文本。
     *
     * @param value 待处理的字段值
     * @param name  待解析的名称
     * @return 通过非空白校验的原值
     */
    private static String requireText(String value, String name) {
        if (StrKit.isBlank(value)) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    /**
     * 允许省略可选文本，提供时拒绝空白值。
     *
     * @param value 待处理的字段值
     * @param name  待解析的名称
     * @return 原值或 {@code null}
     */
    private static String optionalText(String value, String name) {
        return Objects.isNull(value) ? null : requireText(value, name);
    }

    /**
     * 将可选的事件标识转换为传输文本。
     *
     * @param eventId 可为空的领域事件标识
     * @return 标识字符串，未指定时为空
     */
    private static String id(EventId eventId) {
        return Objects.isNull(eventId) ? null : eventId.asString();
    }

    /**
     * 获取稳定事件标识。
     *
     * @return 稳定事件标识
     */
    public String getEventId() {
        return eventId;
    }

    /**
     * 获取稳定事件标识。
     *
     * @return 稳定事件标识
     */
    public String eventId() {
        return eventId;
    }

    /**
     * 获取公开事件类型。
     *
     * @return 公开事件类型
     */
    public String getEventType() {
        return eventType;
    }

    /**
     * 获取公开事件类型。
     *
     * @return 公开事件类型
     */
    public String eventType() {
        return eventType;
    }

    /**
     * 获取公开协议版本。
     *
     * @return 公开协议版本
     */
    public int getSchemaVersion() {
        return schemaVersion;
    }

    /**
     * 获取公开协议版本。
     *
     * @return 公开协议版本
     */
    public int schemaVersion() {
        return schemaVersion;
    }

    /**
     * 获取来源聚合类型。
     *
     * @return 来源聚合类型
     */
    public String getAggregateType() {
        return aggregateType;
    }

    /**
     * 获取来源聚合类型。
     *
     * @return 来源聚合类型
     */
    public String aggregateType() {
        return aggregateType;
    }

    /**
     * 获取来源聚合标识。
     *
     * @return 来源聚合标识
     */
    public String getAggregateId() {
        return aggregateId;
    }

    /**
     * 获取来源聚合标识。
     *
     * @return 来源聚合标识
     */
    public String aggregateId() {
        return aggregateId;
    }

    /**
     * 获取来源聚合版本。
     *
     * @return 来源聚合版本，未知时为空
     */
    public Long getAggregateVersion() {
        return aggregateVersion;
    }

    /**
     * 获取来源聚合版本。
     *
     * @return 来源聚合版本，未知时为空
     */
    public Long aggregateVersion() {
        return aggregateVersion;
    }

    /**
     * 获取可选租户标识。
     *
     * @return 可选租户标识
     */
    public String getTenantId() {
        return tenantId;
    }

    /**
     * 获取可选租户标识。
     *
     * @return 可选租户标识
     */
    public String tenantId() {
        return tenantId;
    }

    /**
     * 获取领域事实发生时间。
     *
     * @return 领域事实发生时间
     */
    public Instant getOccurredAt() {
        return occurredAt;
    }

    /**
     * 获取领域事实发生时间。
     *
     * @return 领域事实发生时间
     */
    public Instant occurredAt() {
        return occurredAt;
    }

    /**
     * 获取可选关联标识。
     *
     * @return 可选关联标识
     */
    public String getCorrelationId() {
        return correlationId;
    }

    /**
     * 获取可选关联标识。
     *
     * @return 可选关联标识
     */
    public String correlationId() {
        return correlationId;
    }

    /**
     * 获取可选直接因果标识。
     *
     * @return 可选直接因果标识
     */
    public String getCausationId() {
        return causationId;
    }

    /**
     * 获取可选直接因果标识。
     *
     * @return 可选直接因果标识
     */
    public String causationId() {
        return causationId;
    }

    /**
     * 返回载荷的防御性副本，防止调用方修改公开事件契约。
     *
     * @return JSON 载荷副本
     */
    public JsonNode getPayload() {
        return payload.deepCopy();
    }

    /**
     * 返回载荷的防御性副本。
     *
     * @return JSON 载荷副本
     */
    public JsonNode payload() {
        return payload.deepCopy();
    }

    /**
     * 比较完整公开事件元数据与载荷。
     *
     * @param other 另一个对象
     * @return 是否具有相同事件值
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (Objects.isNull(other) || getClass() != other.getClass()) {
            return false;
        }
        IntegrationEventEnvelope that = (IntegrationEventEnvelope) other;
        return schemaVersion == that.schemaVersion
                && Objects.equals(eventId, that.eventId)
                && Objects.equals(eventType, that.eventType)
                && Objects.equals(aggregateType, that.aggregateType)
                && Objects.equals(aggregateId, that.aggregateId)
                && Objects.equals(aggregateVersion, that.aggregateVersion)
                && Objects.equals(tenantId, that.tenantId)
                && Objects.equals(occurredAt, that.occurredAt)
                && Objects.equals(correlationId, that.correlationId)
                && Objects.equals(causationId, that.causationId)
                && Objects.equals(payload, that.payload);
    }

    /**
     * 按集成事件的完整值计算哈希码。
     *
     * @return 与完整事件值一致的哈希码
     */
    @Override
    public int hashCode() {
        return Objects.hash(eventId, eventType, schemaVersion, aggregateType, aggregateId, aggregateVersion,
                tenantId, occurredAt, correlationId, causationId, payload);
    }

    /**
     * 日志描述只包含路由元数据，不输出业务载荷。
     *
     * @return 不含业务载荷的事件描述
     */
    @Override
    public String toString() {
        return "IntegrationEventEnvelope[eventId=" + eventId + ", eventType=" + eventType
                + ", schemaVersion=" + schemaVersion + ", aggregateType=" + aggregateType
                + ", aggregateId=" + aggregateId + ", aggregateVersion=" + aggregateVersion
                + ", occurredAt=" + occurredAt + "]";
    }

    /**
     * 集成事件构建器，应用服务显式提供公开类型、schema 和业务载荷。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Builder {
        /**
         * 公开事件的稳定标识。
         */
        private String eventId;
        /**
         * 订阅方识别消息使用的事件类型。
         */
        private String eventType;
        /**
         * 集成事件对外协议的版本。
         */
        private int schemaVersion;
        /**
         * 产生事件的聚合类型。
         */
        private String aggregateType;
        /**
         * 产生事件的聚合标识。
         */
        private String aggregateId;
        /**
         * 产生事件时的聚合版本。
         */
        private Long aggregateVersion;
        /**
         * 记录所属的租户标识。
         */
        private String tenantId;
        /**
         * 领域事实发生的时间。
         */
        private Instant occurredAt;
        /**
         * 串联同一业务过程的关联标识。
         */
        private String correlationId;
        /**
         * 直接触发本次事件的上游事件标识。
         */
        private String causationId;
        /**
         * 集成事件对外提供的业务载荷。
         */
        private JsonNode payload;

        /**
         * 从空的集成事件定义开始逐项收集字段。
         */
        private Builder() {
        }

        /**
         * 从领域事件复制稳定身份、聚合路径、时间和因果元数据。
         *
         * @param event 领域事件
         * @return 当前构建器
         */
        public Builder fromDomainEvent(DomainEvent<?> event) {
            DomainEvent<?> actual = Objects.requireNonNull(event, "event must not be null");
            EntityId root = actual.getEntityIdPath().first();
            this.eventId = actual.getEventId().asString();
            this.aggregateType = root.getType().asString();
            this.aggregateId = root.asString();
            this.aggregateVersion = actual.getAggregateVersionInteger();
            this.occurredAt = actual.getEventTimestamp().toInstant();
            this.correlationId = id(actual.getCorrelationId());
            this.causationId = id(actual.getCausationId());
            return this;
        }

        /**
         * 显式设置公开聚合类型；非 ES 的 StringEntityId 事件可由应用映射器覆盖默认根类型。
         *
         * @param aggregateType 业务聚合类型
         * @return 当前构建器
         */
        public Builder aggregateType(String aggregateType) {
            this.aggregateType = aggregateType;
            return this;
        }

        /**
         * 显式设置公开聚合标识。
         *
         * @param aggregateId 业务聚合标识
         * @return 当前构建器
         */
        public Builder aggregateId(String aggregateId) {
            this.aggregateId = aggregateId;
            return this;
        }

        /**
         * 显式设置公开聚合版本，可选。
         *
         * @param aggregateVersion 聚合版本，未知时可为 null
         * @return 当前构建器
         */
        public Builder aggregateVersion(Long aggregateVersion) {
            this.aggregateVersion = aggregateVersion;
            return this;
        }

        /**
         * 设置公开事件类型。
         *
         * @param eventType 稳定事件类型
         * @return 当前构建器
         */
        public Builder eventType(String eventType) {
            this.eventType = eventType;
            return this;
        }

        /**
         * 设置公开协议版本。
         *
         * @param schemaVersion 正整数协议版本
         * @return 当前构建器
         */
        public Builder schemaVersion(int schemaVersion) {
            this.schemaVersion = schemaVersion;
            return this;
        }

        /**
         * 设置可选租户标识。
         *
         * @param tenantId 租户标识
         * @return 当前构建器
         */
        public Builder tenantId(String tenantId) {
            this.tenantId = tenantId;
            return this;
        }

        /**
         * 设置公开 JSON 载荷，构造时会进行防御性复制。
         *
         * @param payload JSON 业务载荷
         * @return 当前构建器
         */
        public Builder payload(JsonNode payload) {
            this.payload = payload;
            return this;
        }

        /**
         * 构造并校验集成事件。
         *
         * @return 不可变集成事件信封
         */
        public IntegrationEventEnvelope build() {
            return new IntegrationEventEnvelope(eventId, eventType, schemaVersion, aggregateType, aggregateId,
                    aggregateVersion, tenantId, occurredAt, correlationId, causationId, payload);
        }
    }
}
