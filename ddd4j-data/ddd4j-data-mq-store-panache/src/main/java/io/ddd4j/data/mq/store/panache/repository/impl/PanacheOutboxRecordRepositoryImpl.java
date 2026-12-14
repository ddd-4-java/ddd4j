package io.ddd4j.data.mq.store.panache.repository.impl;

import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.repository.JpaOutboxRecordRepository;
import io.ddd4j.data.mq.store.jpa.repository.impl.JpaOutboxRecordRepositoryImpl;
import io.ddd4j.data.mq.store.panache.model.OutboxRecord;
import io.ddd4j.data.mq.store.panache.query.OutboxRecordQuery;
import io.ddd4j.data.mq.store.panache.repository.PanacheOutboxRecordRepository;
import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * 在已加入 JTA 的上下文内执行消息投递，不启动本地事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class PanacheOutboxRecordRepositoryImpl
        extends BaseRepositoryImpl<OutboxRecord, OutboxRecordEntity, OutboxRecordQuery, Long>
        implements PanacheOutboxRecordRepository {

    /**
     * CDI 注入的持久化上下文。
     */
    private final EntityManager entityManager;

    /**
     * 与 JPA 共享同一套租约条件和批量更新。
     */
    private final JpaOutboxRecordRepository transitions;

    /**
     * 绑定当前事务使用的实体管理器。
     *
     * @param entityManager 容器管理的实体管理器
     */
    public PanacheOutboxRecordRepositoryImpl(EntityManager entityManager) {
        super(Scope.STORAGE);
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
        this.transitions = new JpaOutboxRecordRepositoryImpl(entityManager);
    }

    @Override
    public OutboxRecordEntity insertData(OutboxRecordEntity row) {
        OutboxRecordEntity inserted = super.insertData(entityManager, row);
        entityManager.flush();
        return inserted;
    }

    @Override
    public List<OutboxRecordEntity> claim(String leaseOwner, Instant now, Instant leaseUntil, int limit) {
        return transitions.claim(leaseOwner, now, leaseUntil, limit);
    }

    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        return transitions.markPublished(messageId, leaseOwner, publishedAt);
    }

    @Override
    public OptionalInt currentAttempts(String messageId, String leaseOwner, Instant failedAt) {
        return transitions.currentAttempts(messageId, leaseOwner, failedAt);
    }

    @Override
    public boolean reschedule(String messageId, String leaseOwner, Instant failedAt, int currentAttempts,
                              MQOutboxStatus nextStatus, Instant nextAvailableAt, String lastError) {
        return transitions.reschedule(messageId, leaseOwner, failedAt, currentAttempts, nextStatus, nextAvailableAt, lastError);
    }

    @Override
    public boolean replay(String messageId, Instant availableAt) {
        return transitions.replay(messageId, availableAt);
    }
}
