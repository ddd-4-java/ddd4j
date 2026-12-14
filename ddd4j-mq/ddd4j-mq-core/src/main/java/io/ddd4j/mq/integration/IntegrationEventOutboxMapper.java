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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.message.MessageHeaders;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 将版本化集成事件映射为通用 Outbox 快照，供同步与响应式存储共同复用。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class IntegrationEventOutboxMapper {

    /**
     * 处理事件或消息头 JSON 的映射器。
     */
    private final ObjectMapper objectMapper;

    /**
     * 创建公开协议到 Outbox 的映射器。
     *
     * @param objectMapper 不包含不受控 Java 类型实例化规则的 JSON 序列化器
     */
    public IntegrationEventOutboxMapper(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * 映射版本化事件及稳定消息头，不执行任何持久化或 Broker 操作。
     *
     * @param event       集成事件
     * @param destination Broker 目的地
     * @param availableAt 首次可投递时间
     * @return 待投递 Outbox 快照
     */
    public MQOutboxRecord toRecord(IntegrationEventEnvelope event, String destination, Instant availableAt) {
        IntegrationEventEnvelope actual = Objects.requireNonNull(event, "event must not be null");
        Objects.requireNonNull(availableAt, "availableAt must not be null");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(MQDeliveryHeaders.MESSAGE_ID, actual.eventId());
        headers.put(IntegrationEventHeaders.EVENT_TYPE, actual.eventType());
        headers.put(IntegrationEventHeaders.SCHEMA_VERSION, String.valueOf(actual.schemaVersion()));
        headers.put(IntegrationEventHeaders.AGGREGATE_TYPE, actual.aggregateType());
        headers.put(IntegrationEventHeaders.AGGREGATE_ID, actual.aggregateId());
        headers.put(IntegrationEventHeaders.OCCURRED_AT, actual.occurredAt().toString());
        if (Objects.nonNull(actual.aggregateVersion())) {
            headers.put(IntegrationEventHeaders.AGGREGATE_VERSION, String.valueOf(actual.aggregateVersion()));
        }
        if (Objects.nonNull(actual.tenantId())) {
            headers.put(MessageHeaders.HEADER_TENANT_ID, actual.tenantId());
        }
        if (Objects.nonNull(actual.correlationId())) {
            headers.put(MQDeliveryHeaders.CORRELATION_ID, actual.correlationId());
        }
        if (Objects.nonNull(actual.causationId())) {
            headers.put(MQDeliveryHeaders.CAUSATION_ID, actual.causationId());
        }
        return MQOutboxRecord.pending(actual.eventId(), destination, serialize(actual), headers, availableAt);
    }

    /**
     * 将集成事件转换为发件箱保存的消息体。
     *
     * @param event 待序列化的集成事件
     * @return 序列化后的事件文本
     */
    private String serialize(IntegrationEventEnvelope event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot serialize integration event " + event.eventType(), exception);
        }
    }
}
