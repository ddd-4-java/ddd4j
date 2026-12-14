package io.ddd4j.data.mq.store.panache.repository;

import io.ddd4j.data.mq.store.jpa.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.repository.JpaInboxRecordRepository;
import io.ddd4j.data.mq.store.panache.model.InboxRecord;
import io.ddd4j.data.mq.store.panache.query.InboxRecordQuery;
import io.ddd4j.data.panache.repository.PanacheAggregateRepository;

/**
 * Panache 的消费去重仓储，JTA 操作和 JPA 共享消息实体及状态约束。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface PanacheInboxRecordRepository
        extends PanacheAggregateRepository<InboxRecord, InboxRecordEntity, InboxRecordQuery, Long>, JpaInboxRecordRepository {
}
