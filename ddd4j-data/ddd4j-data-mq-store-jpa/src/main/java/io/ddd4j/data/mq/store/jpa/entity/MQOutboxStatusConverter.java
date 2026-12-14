package io.ddd4j.data.mq.store.jpa.entity;

import io.ddd4j.mq.delivery.MQOutboxStatus;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Objects;

/**
 * 将投递状态映射到五种消息存储共用的数据库编码。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Converter
final class MQOutboxStatusConverter implements AttributeConverter<MQOutboxStatus, Short> {
    /**
     * 将状态转换为与枚举排列顺序无关的持久化编码。
     *
     * @param state 要持久化的发件箱状态
     * @return 状态编码，传入空值时返回空
     */
    @Override
    public Short convertToDatabaseColumn(MQOutboxStatus state) {
        return Objects.isNull(state) ? null : state.code();
    }

    /**
     * 按持久化编码还原投递状态。
     *
     * @param value 数据库保存的状态编码
     * @return 对应的投递状态，空列返回空
     */
    @Override
    public MQOutboxStatus convertToEntityAttribute(Short value) {
        return Objects.isNull(value) ? null : MQOutboxStatus.fromCode(value);
    }
}
