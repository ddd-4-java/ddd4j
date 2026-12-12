package io.ddd4j.data.mq.store.panache;

import io.ddd4j.data.panache.transaction.PanacheTransactions;
import io.ddd4j.data.mq.store.jpa.JpaMQInboxStore;
import jakarta.inject.Singleton;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/** 将去重登记绑定到 Panache 消费业务所在的 JTA 事务。 */
@Singleton
public class PanacheMQInboxStore extends JpaMQInboxStore {

    /** @param entityManager Quarkus 管理的事务作用域实体管理器代理 */
    @Inject
    public PanacheMQInboxStore(EntityManager entityManager) {
        super(entityManager);
    }

    @Override
    protected void requireBusinessTransaction(String message) {
        PanacheTransactions.requireJoined(entityManager, message);
    }
}
