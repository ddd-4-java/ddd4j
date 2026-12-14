package io.ddd4j.data.event.store.panache.query;

import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.data.event.store.panache.model.StoredEventRecord;
import jakarta.persistence.TypedQuery;
import lombok.Getter;

import java.util.Objects;

/**
 * 在发起操作时固定租户和类型化聚合标识。计数、流读取和追加必须使用同一组键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
public final class StoredEventQuery extends Query<StoredEventRecord> {

    /**
     * 发起操作的租户。
     */
    private final String tenantId;
    /**
     * 聚合类型。
     */
    private final String aggregateType;
    /**
     * 带类型前缀的聚合标识。
     */
    private final String aggregateId;

    private StoredEventQuery(String aggregateType, AggregateRootId aggregateId) {
        this.tenantId = EventStoreTenant.current();
        this.aggregateType = Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        this.aggregateId = Objects.requireNonNull(aggregateId, "aggregateId must not be null").asTypedString();
    }

    /**
     * 为当前租户构造事件流查询。
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合标识
     * @return 当前事件流的查询键
     */
    public static StoredEventQuery stream(String aggregateType, AggregateRootId aggregateId) {
        return new StoredEventQuery(aggregateType, aggregateId);
    }

    /**
     * 将三项流条件一起绑定到计数或读取语句。
     *
     * @param query 使用流条件的 JPQL 查询
     * @param <T>   查询结果类型
     * @return 完成绑定的查询
     */
    public <T> TypedQuery<T> bind(TypedQuery<T> query) {
        return query.setParameter("tenant", tenantId)
                .setParameter("aggregateType", aggregateType)
                .setParameter("aggregateId", aggregateId);
    }
}
