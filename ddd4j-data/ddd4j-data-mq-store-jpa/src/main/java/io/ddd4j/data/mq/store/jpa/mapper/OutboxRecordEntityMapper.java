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
package io.ddd4j.data.mq.store.jpa.mapper;

import com.google.common.collect.ImmutableMap;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.message.MessageHeaders;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 在不可变 Outbox 快照与可变 JPA 行实体之间转换，避免领域对象承担持久化注解。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class OutboxRecordEntityMapper {

    /**
     * 发件箱消息头的 JSON 映射器。
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();
    /**
     * 消息头反序列化时保留键值类型的引用。
     */
    private static final TypeReference<LinkedHashMap<String, String>> HEADERS = new TypeReference<LinkedHashMap<String, String>>() {
    };

    /**
     * 发件箱记录和实体之间的转换通过静态方法完成。
     */
    private OutboxRecordEntityMapper() {
    }

    /**
     * 将待发消息及投递进度转为持久化实体。
     *
     * @param record 包含投递状态的发件箱记录
     * @return 可写入发件箱的实体
     */
    public static OutboxRecordEntity toEntity(MQOutboxRecord record) {
        OutboxRecordEntity entity = new OutboxRecordEntity();
        entity.setMessageId(record.messageId());
        entity.setTenantId(record.headers().get(MessageHeaders.HEADER_TENANT_ID));
        entity.setDestination(record.destination());
        entity.setPayload(record.payload());
        entity.setHeaders(writeHeaders(record.headers()));
        entity.setStatus(record.status());
        entity.setAvailableAt(record.availableAt());
        entity.setLeaseOwner(record.leaseOwner());
        entity.setLeaseUntil(record.leaseUntil());
        entity.setAttempts(record.attempts());
        entity.setLastError(record.lastError());
        entity.setPublishedAt(record.publishedAt());
        return entity;
    }

    /**
     * 从持久化数据恢复消息和投递状态。
     *
     * @param entity 保存发件箱记录的实体
     * @return 包含消息头与租约信息的发件箱记录
     */
    public static MQOutboxRecord toRecord(OutboxRecordEntity entity) {
        return new MQOutboxRecord(entity.getMessageId(), entity.getDestination(), entity.getPayload(),
                readHeaders(entity.getHeaders()), entity.getStatus(), entity.getAvailableAt(),
                entity.getLeaseOwner(), entity.getLeaseUntil(), entity.getAttempts(), entity.getLastError(),
                entity.getPublishedAt());
    }

    /**
     * 将消息头序列化到发件箱列。
     *
     * @param headers 消息头键值对
     * @return 消息头的 JSON 表示
     */
    private static String writeHeaders(Map<String, String> headers) {
        try {
            return MAPPER.writeValueAsString(headers);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot serialize outbox headers", exception);
        }
    }

    /**
     * 解析发件箱中保存的消息头。
     *
     * @param json 消息头的 JSON 文本
     * @return 供消息发送端使用的键值对
     */
    private static Map<String, String> readHeaders(String json) {
        if (StrKit.isBlank(json)) {
            return ImmutableMap.of();
        }
        try {
            return MAPPER.readValue(json, HEADERS);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot deserialize outbox headers", exception);
        }
    }
}
