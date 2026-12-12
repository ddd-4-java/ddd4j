package io.ddd4j.data.mq.store.jpa.entity;

import io.ddd4j.mq.delivery.MQOutboxStatus;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Objects;

/** 将投递状态映射到五种消息存储共用的数据库编码。 */
@Converter
final class MQOutboxStatusConverter implements AttributeConverter<MQOutboxStatus, Short> {
    @Override
    public Short convertToDatabaseColumn(MQOutboxStatus state) {
        return Objects.isNull(state) ? null : state.code();
    }

    @Override
    public MQOutboxStatus convertToEntityAttribute(Short value) {
        return Objects.isNull(value) ? null : MQOutboxStatus.fromCode(value);
    }
}
