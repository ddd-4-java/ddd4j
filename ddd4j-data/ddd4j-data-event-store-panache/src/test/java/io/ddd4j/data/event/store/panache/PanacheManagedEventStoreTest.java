package io.ddd4j.data.event.store.panache;

import io.ddd4j.data.event.store.panache.PanacheEventStoreTest.OrderCreatedEvent;
import io.ddd4j.data.event.store.panache.PanacheEventStoreTest.TestAggregateRootId;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 Quarkus 的事务代理会在独立追加后恢复外层事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@QuarkusTest
class PanacheManagedEventStoreTest {

    /**
     * 宿主管理的事件持久化上下文。
     */
    @Inject
    EntityManager entityManager;

    /**
     * 独立事务已追加的事件不受被挂起事务回滚影响。
     */
    @Test
    void independentAppendSurvivesRollbackOfSuspendedTransaction() {
        TestAggregateRootId id = new TestAggregateRootId("order-panache-independent");
        OrderCreatedEvent event = new OrderCreatedEvent(id);
        PanacheEventStore store = PanacheEventStore.managed(entityManager);
        QuarkusTransaction.begin();
        try {
            store.append("Order", id, Collections.singletonList(event), 0);
            assertTrue(entityManager.isJoinedToTransaction());
        } finally {
            QuarkusTransaction.rollback();
        }
        QuarkusTransaction.requiringNew().run(() -> {
            assertEquals(1, store.read("Order", id).size());
            assertEquals(event.getEventId(), store.read("Order", id).get(0).eventId());
        });
    }
}
