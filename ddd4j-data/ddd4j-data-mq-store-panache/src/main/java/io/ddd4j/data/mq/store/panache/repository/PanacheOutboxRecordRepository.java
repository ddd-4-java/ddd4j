package io.ddd4j.data.mq.store.panache.repository;

import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.repository.JpaOutboxRecordRepository;
import io.ddd4j.data.mq.store.panache.model.OutboxRecord;
import io.ddd4j.data.mq.store.panache.query.OutboxRecordQuery;
import io.ddd4j.data.panache.repository.PanacheAggregateRepository;

/**
 * Panache 的消息投递仓储，JTA 操作和 JPA 共享消息实体及状态约束。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface PanacheOutboxRecordRepository
        extends PanacheAggregateRepository<OutboxRecord, OutboxRecordEntity, OutboxRecordQuery, Long>, JpaOutboxRecordRepository {
}
