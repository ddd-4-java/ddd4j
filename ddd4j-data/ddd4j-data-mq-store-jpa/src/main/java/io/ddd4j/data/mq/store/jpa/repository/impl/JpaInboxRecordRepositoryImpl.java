package io.ddd4j.data.mq.store.jpa.repository.impl;

import io.ddd4j.data.mq.store.jpa.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.repository.JpaInboxRecordRepository;
import jakarta.persistence.EntityManager;

import java.util.Objects;

/**
 * 绑定调用方的 EntityManager，所有写入都参与入口已经选定的事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class JpaInboxRecordRepositoryImpl implements JpaInboxRecordRepository {

    /**
     * 业务事务或独立派发事务绑定的实体管理器。
     */
    private final EntityManager entityManager;

    /**
     * 复用宿主提供的持久化上下文。
     *
     * @param entityManager JPA 实体管理器
     */
    public JpaInboxRecordRepositoryImpl(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
    }

    /**
     * 使用当前持久化上下文检查消费组合，最终并发仲裁仍由唯一约束负责。
     *
     * @param entityManager 当前消费事务的持久化上下文
     * @param record        消费登记记录
     * @return 该消费者是否已登记消息
     */
    public static boolean exists(EntityManager entityManager, InboxRecordEntity record) {
        return !entityManager.createQuery("""
                        select e.id from InboxRecordEntity e
                        where e.consumerId = :consumerId and e.messageId = :messageId
                        """, Long.class)
                .setParameter("consumerId", record.getConsumerId())
                .setParameter("messageId", record.getMessageId())
                .setMaxResults(1)
                .getResultList().isEmpty();
    }

    @Override
    public boolean insertIfAbsent(InboxRecordEntity record) {
        if (exists(entityManager, record)) {
            return false;
        }
        entityManager.persist(record);
        entityManager.flush();
        return true;
    }
}
