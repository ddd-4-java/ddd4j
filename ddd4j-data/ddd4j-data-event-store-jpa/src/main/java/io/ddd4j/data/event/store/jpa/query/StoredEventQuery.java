package io.ddd4j.data.event.store.jpa.query;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.data.event.store.jpa.model.StoredEventRecord;

import java.util.Objects;

/** 使用通用 Query 表达按流、版本区间和全局位置的有序读取。 */
public final class StoredEventQuery extends Query<StoredEventRecord> {

    private static final long serialVersionUID = 1L;

    /**
     * @param aggregateType 聚合类型
     * @param aggregateId 带类型前缀的聚合标识
     * @return 指定聚合的事件流，按流版本升序
     */
    public static StoredEventQuery stream(String aggregateType, String aggregateId) {
        StoredEventQuery query = new StoredEventQuery();
        query.eq(StoredEventRecord::getAggregateType, Objects.requireNonNull(aggregateType, "aggregateType"));
        query.eq(StoredEventRecord::getAggregateId, Objects.requireNonNull(aggregateId, "aggregateId"));
        query.orderByAsc(StoredEventRecord::getVersion);
        return query;
    }

    /**
     * @param position 包含在结果内的首个全局位置
     * @return 指定全局位置及其后的可见事件，按位置升序
     */
    public static StoredEventQuery fromPosition(long position) {
        StoredEventQuery query = new StoredEventQuery();
        query.ge(StoredEventRecord::getPosition, position);
        query.orderByAsc(StoredEventRecord::getPosition);
        return query;
    }
}
