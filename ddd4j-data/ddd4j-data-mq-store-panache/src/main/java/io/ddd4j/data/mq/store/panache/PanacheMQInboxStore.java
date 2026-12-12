package io.ddd4j.data.mq.store.panache;

import io.ddd4j.data.mq.store.jpa.JpaMQInboxStore;
import io.ddd4j.mq.delivery.MQInboxStore;
import jakarta.inject.Singleton;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import java.time.Instant;

/** 将去重登记绑定到 Panache 消费业务所在的 JTA 事务。 */
@Singleton
public class PanacheMQInboxStore implements MQInboxStore {
    private final JpaMQInboxStore inbox;

    /** @param entityManager Quarkus 管理的事务作用域实体管理器代理 */
    @Inject
    public PanacheMQInboxStore(EntityManager entityManager) {
        this.inbox = new JpaMQInboxStore(entityManager);
    }

    @Override
    public boolean recordIfAbsent(String consumerId, String messageId, Instant processedAt) {
        return inbox.recordIfAbsent(consumerId, messageId, processedAt);
    }
}
