package io.ddd4j.data.event.store.panache.repository;

import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventEntity;
import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventId;
import io.ddd4j.data.event.store.panache.model.StoredEventRecord;
import io.ddd4j.data.event.store.panache.query.StoredEventQuery;
import io.ddd4j.data.panache.repository.PanacheAggregateRepository;

import java.util.List;

/**
 * Panache 事件行的追加与查询契约。调用方负责事务和冲突重试，仓储不得改写历史。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface PanacheStoredEventRepository
        extends PanacheAggregateRepository<StoredEventRecord, PanacheStoredEventEntity, StoredEventQuery, PanacheStoredEventId> {

    /**
     * 统计流内已有版本数。
     *
     * @param stream 租户及流标识
     * @return 当前流版本
     */
    long count(StoredEventQuery stream);

    /**
     * 查询所有租户共享的下一个位置。并发抢占由位置唯一约束裁决。
     *
     * @return 下一全局位置
     */
    long nextPosition();

    /**
     * 读取流内闭区间。
     *
     * @param stream      租户及流标识
     * @param fromVersion 起始版本
     * @param toVersion   结束版本
     * @return 版本升序排列的事件行
     */
    List<PanacheStoredEventEntity> findList(StoredEventQuery stream, long fromVersion, long toVersion);

    /**
     * 读取当前租户在全局序列上的事件。
     *
     * @param fromPosition 起始位置，包含该位置
     * @param limit        读取上限
     * @return 位置升序排列的事件行
     */
    List<PanacheStoredEventEntity> findFromPosition(long fromPosition, int limit);
}
