package io.ddd4j.data.event.store.mybatis.repository;

import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.core.cqrs.eventstore.StoredAggregateId;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.data.event.store.mybatis.entity.StoredEventEntity;
import io.ddd4j.data.event.store.mybatis.mapper.EventMapper;
import io.ddd4j.kit.lang.IdKit;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 只能按批追加、按版本或全局位置查询的事件历史。流版本仅对当前租户有效。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface StoredEventOperations {

    /**
     * 校验当前租户的流版本，按全局位置组装事件。调用方负责在同一会话逐行写入。
     *
     * @param mapper          当前事务的事件表映射
     * @param serializer      领域事件序列化器
     * @param aggregateType   聚合类型
     * @param aggregateId     带类型的聚合标识
     * @param events          有序事件
     * @param expectedVersion 预期流版本
     * @param insert          当前框架的写入操作
     */
    static void append(EventMapper mapper, EventPayloadSerializer serializer, String aggregateType,
                       String aggregateId, List<? extends DomainEvent<?>> events, long expectedVersion,
                       Consumer<StoredEventEntity> insert) {
        String tenant = EventStoreTenant.current();
        long version = mapper.version(tenant, aggregateType, aggregateId);
        if (version != expectedVersion) {
            throw new AggregateVersionConflictException(aggregateType, new StoredAggregateId(aggregateId).asString(), expectedVersion, version);
        }
        long position = mapper.position();
        for (DomainEvent<?> event : events) {
            StoredEventEntity row = new StoredEventEntity();
            row.setTenantId(tenant);
            row.setId(IdKit.nextSnowflakeId());
            row.setCreatedTime(LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
            row.setAggregateType(aggregateType);
            row.setAggregateId(aggregateId);
            row.setVersion(++version);
            row.setPosition(++position);
            row.setEventType(event.getClass().getName());
            row.setEventId(event.getEventId().asString());
            row.setCorrelationId(Objects.isNull(event.getCorrelationId()) ? null : event.getCorrelationId().asString());
            row.setCausationId(Objects.isNull(event.getCausationId()) ? null : event.getCausationId().asString());
            row.setPayload(serializer.serialize(event));
            row.setTimestamp(event.getEventTimestamp().withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
            insert.accept(row);
        }
    }

    /**
     * 在一个会话中校验流版本，分配全局位置并追加全部事件。
     *
     * @param aggregateType   聚合类型
     * @param aggregateId     带类型的聚合标识
     * @param events          本次追加的有序事件
     * @param expectedVersion 本批次之前的流版本
     */
    void insertBatch(String aggregateType, String aggregateId, List<? extends DomainEvent<?>> events, long expectedVersion);

    /**
     * 读取当前租户的流内闭区间。
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   带类型的聚合标识
     * @param fromVersion   起始版本
     * @param toVersion     结束版本
     * @return 按版本升序排列的行
     */
    List<StoredEventEntity> findList(String aggregateType, String aggregateId, long fromVersion, long toVersion);

    /**
     * 从当前租户在全局序列中的指定位置开始读取。
     *
     * @param fromPosition 起始位置，包含该位置
     * @param limit        读取上限
     * @return 按位置升序排列的行
     */
    List<StoredEventEntity> findFromPosition(long fromPosition, int limit);
}
