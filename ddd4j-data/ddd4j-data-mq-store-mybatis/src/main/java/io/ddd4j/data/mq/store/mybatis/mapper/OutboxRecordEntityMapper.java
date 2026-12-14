package io.ddd4j.data.mq.store.mybatis.mapper;

import com.google.common.collect.ImmutableMap;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import io.ddd4j.data.mq.store.mybatis.entity.OutboxRecordEntity;
import io.ddd4j.kit.lang.JsonKit;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.message.MessageHeaders;

import java.util.Map;

/**
 * 统一 MyBatis 与 MyBatis-Plus 的消息头 JSON、租户字段和状态码映射。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class OutboxRecordEntityMapper {

    /**
     * 读取消息头时使用的字符串键值映射类型。
     */
    private static final TypeReference<Map<String, String>> HEADER_TYPE = new TypeReference<Map<String, String>>() {
    };

    private OutboxRecordEntityMapper() {
    }

    /**
     * 保留原始消息及其投递进度，写入租户列供检索。
     *
     * @param record 本次追加的消息
     * @return 用于插入的消息行
     */
    public static OutboxRecordEntity toEntity(MQOutboxRecord record) {
        OutboxRecordEntity row = new OutboxRecordEntity();
        row.setMessageId(record.messageId());
        row.setDestination(record.destination());
        row.setPayload(record.payload());
        row.setTenantId(record.headers().get(MessageHeaders.HEADER_TENANT_ID));
        row.setStatus(record.status().code());
        row.setAvailableAt(record.availableAt());
        row.setLeaseOwner(record.leaseOwner());
        row.setLeaseUntil(record.leaseUntil());
        row.setAttempts(record.attempts());
        row.setLastError(record.lastError());
        row.setPublishedAt(record.publishedAt());
        try {
            row.setHeaders(JsonKit.DEFAULT_OBJECT_MAPPER.writeValueAsString(record.headers()));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot append message", failure);
        }
        return row;
    }

    /**
     * 从 Mapper 返回的行恢复待投递消息。
     *
     * @param row 待映射的数据行
     * @return 包含当前投递进度的发件箱记录
     */
    public static MQOutboxRecord toRecord(OutboxRecordEntity row) {
        String json = row.getHeaders();
        Map<String, String> headers;
        try {
            headers = StrKit.isBlank(json) ? ImmutableMap.of() : JsonKit.DEFAULT_OBJECT_MAPPER.readValue(json, HEADER_TYPE);
        } catch (JsonProcessingException invalidHeaders) {
            throw new IllegalArgumentException("Cannot deserialize outbox headers", invalidHeaders);
        }
        return new MQOutboxRecord(row.getMessageId(), row.getDestination(), row.getPayload(), headers,
                MQOutboxStatus.fromCode(row.getStatus()),
                row.getAvailableAt(), row.getLeaseOwner(), row.getLeaseUntil(), row.getAttempts(), row.getLastError(),
                row.getPublishedAt());
    }
}
