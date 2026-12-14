package io.ddd4j.data.mq.store.panache;

import io.ddd4j.data.mq.store.jpa.JpaMQInboxStore;
import io.ddd4j.data.mq.store.panache.repository.impl.PanacheInboxRecordRepositoryImpl;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;

/**
 * 将去重登记绑定到 Panache 消费业务所在的 JTA 事务。
 *
 * <p>通过 {@link PanacheInboxRecordRepositoryImpl} 复用 JPA 条件操作。去重登记与业务操作共用 JTA 事务。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Singleton
public class PanacheMQInboxStore extends JpaMQInboxStore {

    /**
     * 绑定与消费业务共用事务的收件箱存储。
     *
     * @param entityManager Quarkus 管理的事务作用域实体管理器代理
     */
    @Inject
    public PanacheMQInboxStore(EntityManager entityManager) {
        super(entityManager, new PanacheInboxRecordRepositoryImpl(entityManager));
    }

    /**
     * 通过 Panache 校验实体管理器已加入当前 JTA 事务。
     *
     * @param message 未加入业务事务时的异常提示
     */
    @Override
    protected void requireBusinessTransaction(String message) {
        PanacheTransactions.requireJoined(entityManager, message);
    }
}
