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
package io.ddd4j.data.mq.store.jpa;

import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import com.google.common.collect.ImmutableMap;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.message.MessageHeaders;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 在不可变 Outbox 快照与可变 JPA 行实体之间转换，避免领域对象承担持久化注解。
 */
final class OutboxRecordEntityMapper {

    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();
    private static final TypeReference<LinkedHashMap<String, String>> HEADERS = new TypeReference<LinkedHashMap<String, String>>() {
    };

    private OutboxRecordEntityMapper() {
    }

    static OutboxRecordEntity toEntity(MQOutboxRecord record) {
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

    static MQOutboxRecord toRecord(OutboxRecordEntity entity) {
        return new MQOutboxRecord(entity.getMessageId(), entity.getDestination(), entity.getPayload(),
                readHeaders(entity.getHeaders()), entity.getStatus(), entity.getAvailableAt(),
                entity.getLeaseOwner(), entity.getLeaseUntil(), entity.getAttempts(), entity.getLastError(),
                entity.getPublishedAt());
    }

    private static String writeHeaders(Map<String, String> headers) {
        try {
            return MAPPER.writeValueAsString(headers);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot serialize outbox headers", exception);
        }
    }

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
