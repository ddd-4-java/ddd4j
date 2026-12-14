package io.ddd4j.data.mq.store.panache.repository.impl;

import io.ddd4j.data.mq.store.jpa.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.repository.impl.JpaInboxRecordRepositoryImpl;
import io.ddd4j.data.mq.store.panache.model.InboxRecord;
import io.ddd4j.data.mq.store.panache.query.InboxRecordQuery;
import io.ddd4j.data.mq.store.panache.repository.PanacheInboxRecordRepository;
import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;
import jakarta.persistence.EntityManager;

import java.util.Objects;

/**
 * 在已加入 JTA 的上下文内执行消费去重，不启动本地事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class PanacheInboxRecordRepositoryImpl
        extends BaseRepositoryImpl<InboxRecord, InboxRecordEntity, InboxRecordQuery, Long>
        implements PanacheInboxRecordRepository {

    /**
     * CDI 注入的持久化上下文。
     */
    private final EntityManager entityManager;

    /**
     * 绑定当前事务使用的实体管理器。
     *
     * @param entityManager 容器管理的实体管理器
     */
    public PanacheInboxRecordRepositoryImpl(EntityManager entityManager) {
        super(Scope.STORAGE);
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
    }

    @Override
    public boolean insertIfAbsent(InboxRecordEntity record) {
        if (JpaInboxRecordRepositoryImpl.exists(entityManager, record)) {
            return false;
        }
        super.insertData(entityManager, record);
        entityManager.flush();
        return true;
    }
}
