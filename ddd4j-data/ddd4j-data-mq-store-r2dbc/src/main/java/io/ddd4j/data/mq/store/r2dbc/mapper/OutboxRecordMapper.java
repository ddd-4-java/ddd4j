package io.ddd4j.data.mq.store.r2dbc.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.data.mq.store.r2dbc.entity.OutboxRecordEntity;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.message.MessageHeaders;
import io.r2dbc.spi.Row;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 在驱动的行回调内还原发件箱快照，序列化和反序列化共用宿主的 JSON 配置。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class OutboxRecordMapper {

    /**
     * 宿主配置的消息头序列化器。
     */
    private final ObjectMapper objectMapper;

    /**
     * 使用同一个序列化器读写消息头。
     *
     * @param objectMapper JSON 映射器
     */
    public OutboxRecordMapper(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * 在本次订阅内生成数据库写入行，消息头只编码一次。
     *
     * @param record 待发消息及其投递进度
     * @return 用于绑定参数的消息行
     */
    public OutboxRecordEntity toEntity(MQOutboxRecord record) {
        OutboxRecordEntity row = new OutboxRecordEntity();
        row.setMessageId(record.messageId());
        row.setDestination(record.destination());
        row.setPayload(record.payload());
        row.setHeaders(writeHeaders(record.headers()));
        row.setTenantId(record.headers().get(MessageHeaders.HEADER_TENANT_ID));
        row.setStatus(record.status().code());
        row.setAvailableAt(record.availableAt());
        row.setLeaseOwner(record.leaseOwner());
        row.setLeaseUntil(record.leaseUntil());
        row.setAttempts(record.attempts());
        row.setLastError(record.lastError());
        row.setPublishedAt(record.publishedAt());
        return row;
    }

    /**
     * 从持久化数据恢复消息和投递状态。
     *
     * @param row 待映射的数据行
     * @return 包含消息头与租约信息的发件箱记录
     */
    public MQOutboxRecord toRecord(Row row) {
        return new MQOutboxRecord(
                row.get("msg_id", String.class),
                row.get("destination", String.class),
                row.get("message_body", String.class),
                readHeaders(row.get("message_headers", String.class)),
                MQOutboxStatus.fromCode(row.get("status", Short.class)),
                instant(row, "next_retry_time"),
                row.get("lease_owner", String.class),
                instant(row, "lease_expire_time"),
                row.get("attempt_count", Integer.class),
                row.get("error_msg", String.class),
                instant(row, "published_time"));
    }

    /**
     * 将结果行的时间列转换为时间点。
     *
     * @param row    待映射的数据行
     * @param column 持久化列名
     * @return 指定列对应的时间点
     */
    private Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return Objects.isNull(value) ? null : value.toInstant();
    }

    /**
     * 将消息头序列化到发件箱列。
     *
     * @param headers 消息头键值对
     * @return 消息头的 JSON 表示
     */
    public String writeHeaders(Map<String, String> headers) {
        try {
            return objectMapper.writeValueAsString(headers);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot serialize Outbox headers", exception);
        }
    }

    /**
     * 解析发件箱中保存的消息头。
     *
     * @param headers 消息头的 JSON 文本
     * @return 供消息发送端使用的键值对
     */
    private Map<String, String> readHeaders(String headers) {
        try {
            return objectMapper.readValue(headers,
                    objectMapper.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, String.class));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot deserialize Outbox headers", exception);
        }
    }
}
