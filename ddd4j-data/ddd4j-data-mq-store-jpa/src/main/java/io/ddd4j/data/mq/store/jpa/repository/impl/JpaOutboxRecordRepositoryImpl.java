package io.ddd4j.data.mq.store.jpa.repository.impl;

import io.ddd4j.data.mq.store.jpa.entity.MessageStoreEntity;
import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.repository.JpaOutboxRecordRepository;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * 绑定调用方的 EntityManager，所有写入都参与入口已经选定的事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class JpaOutboxRecordRepositoryImpl implements JpaOutboxRecordRepository {

    /**
     * 业务事务或独立派发事务绑定的实体管理器。
     */
    private final EntityManager entityManager;

    /**
     * 复用宿主提供的持久化上下文。
     *
     * @param entityManager JPA 实体管理器
     */
    public JpaOutboxRecordRepositoryImpl(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
    }

    @Override
    public OutboxRecordEntity insertData(OutboxRecordEntity row) {
        entityManager.persist(row);
        entityManager.flush();
        return row;
    }

    @Override
    public List<OutboxRecordEntity> claim(String leaseOwner, Instant now, Instant leaseUntil, int limit) {
        List<Long> candidateIds = entityManager.createQuery(
                        "select e.id from OutboxRecordEntity e "
                                + "where e.deleted = 0 and e.availableAt <= :now and (e.status = :pending "
                                + "or (e.status = :leased and e.leaseUntil < :now)) "
                                + "order by e.availableAt, e.messageId", Long.class)
                .setParameter("now", now)
                .setParameter("pending", MQOutboxStatus.PENDING)
                .setParameter("leased", MQOutboxStatus.LEASED)
                .setMaxResults(limit)
                .getResultList();
        List<OutboxRecordEntity> claimed = new ArrayList<>(candidateIds.size());
        for (Long rowId : candidateIds) {
            int updated = entityManager.createQuery(
                            "update OutboxRecordEntity e set e.status = :leased, "
                                    + "e.leaseOwner = :owner, e.leaseUntil = :until, e.attempts = e.attempts + 1, e.updatedTime = :updatedTime "
                                    + "where e.id = :rowId and e.deleted = 0 and e.availableAt <= :now and (e.status = :pending "
                                    + "or (e.status = :leased and e.leaseUntil < :now))")
                    .setParameter("leased", MQOutboxStatus.LEASED)
                    .setParameter("owner", leaseOwner)
                    .setParameter("until", leaseUntil)
                    .setParameter("rowId", rowId)
                    .setParameter("updatedTime", MessageStoreEntity.utcNow())
                    .setParameter("pending", MQOutboxStatus.PENDING)
                    .setParameter("now", now)
                    .executeUpdate();
            if (updated == 1) {
                OutboxRecordEntity entity = entityManager.find(OutboxRecordEntity.class, rowId);
                entityManager.refresh(entity);
                claimed.add(entity);
            }
        }
        return claimed;
    }

    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        return entityManager.createQuery(
                        "update OutboxRecordEntity e set e.status = :published, e.publishedAt = :publishedAt, e.updatedTime = :updatedTime "
                                + "where e.messageId = :messageId and e.deleted = 0 and e.leaseOwner = :owner "
                                + "and e.status = :leased and e.leaseUntil >= :publishedAt")
                .setParameter("updatedTime", MessageStoreEntity.utcNow())
                .setParameter("published", MQOutboxStatus.PUBLISHED)
                .setParameter("publishedAt", publishedAt)
                .setParameter("messageId", messageId)
                .setParameter("owner", leaseOwner)
                .setParameter("leased", MQOutboxStatus.LEASED)
                .executeUpdate() == 1;
    }

    @Override
    public boolean replay(String messageId, Instant availableAt) {
        return entityManager.createQuery(
                        "update OutboxRecordEntity e set e.status = :pending, e.availableAt = :availableAt, "
                                + "e.leaseOwner = null, e.leaseUntil = null, e.attempts = 0, "
                                + "e.lastError = null, e.publishedAt = null, e.updatedTime = :updatedTime "
                                + "where e.messageId = :messageId and e.deleted = 0 and e.status = :dead")
                .setParameter("updatedTime", MessageStoreEntity.utcNow())
                .setParameter("pending", MQOutboxStatus.PENDING)
                .setParameter("availableAt", availableAt)
                .setParameter("messageId", messageId)
                .setParameter("dead", MQOutboxStatus.DEAD)
                .executeUpdate() == 1;
    }

    @Override
    public OptionalInt currentAttempts(String messageId, String leaseOwner, Instant failedAt) {
        List<Integer> attempts = entityManager.createQuery(
                        "select e.attempts from OutboxRecordEntity e where e.messageId = :messageId and e.deleted = 0 "
                                + "and e.leaseOwner = :owner and e.status = :leased and e.leaseUntil >= :failedAt",
                        Integer.class)
                .setParameter("messageId", messageId)
                .setParameter("owner", leaseOwner)
                .setParameter("leased", MQOutboxStatus.LEASED)
                .setParameter("failedAt", failedAt)
                .getResultList();
        return attempts.isEmpty() ? OptionalInt.empty() : OptionalInt.of(attempts.get(0));
    }

    @Override
    public boolean reschedule(String messageId, String leaseOwner, Instant failedAt, int currentAttempts,
                              MQOutboxStatus nextStatus, Instant nextAvailableAt, String lastError) {
        return entityManager.createQuery(
                        "update OutboxRecordEntity e set e.status = :status, e.availableAt = :availableAt, "
                                + "e.leaseOwner = null, e.leaseUntil = null, e.lastError = :lastError, e.updatedTime = :updatedTime "
                                + "where e.messageId = :messageId and e.deleted = 0 and e.leaseOwner = :owner "
                                + "and e.status = :leased and e.leaseUntil >= :failedAt and e.attempts = :attempts")
                .setParameter("updatedTime", MessageStoreEntity.utcNow())
                .setParameter("status", nextStatus)
                .setParameter("availableAt", nextAvailableAt)
                .setParameter("lastError", lastError)
                .setParameter("messageId", messageId)
                .setParameter("owner", leaseOwner)
                .setParameter("leased", MQOutboxStatus.LEASED)
                .setParameter("failedAt", failedAt)
                .setParameter("attempts", currentAttempts)
                .executeUpdate() == 1;
    }
}
