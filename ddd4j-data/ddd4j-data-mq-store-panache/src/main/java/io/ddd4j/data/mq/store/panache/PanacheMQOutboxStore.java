package io.ddd4j.data.mq.store.panache;

import io.ddd4j.data.mq.store.jpa.JpaMQOutboxStore;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import jakarta.inject.Singleton;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import java.util.function.Supplier;

/** 追加使用 Panache 的当前持久化上下文，派发由 Narayana 挂起外层事务并独立提交。 */
@Singleton
public class PanacheMQOutboxStore extends JpaMQOutboxStore {

    /** @param entityManager Quarkus 管理的事务作用域实体管理器代理 */
    @Inject
    public PanacheMQOutboxStore(EntityManager entityManager) {
        super(entityManager);
    }

    @Override
    protected void requireBusinessTransaction(String message) {
        PanacheTransactions.requireJoined(entityManager, message);
    }

    @Override
    protected <T> T independent(String operation, Supplier<T> action) {
        return PanacheTransactions.requiringNew(action);
    }
}
