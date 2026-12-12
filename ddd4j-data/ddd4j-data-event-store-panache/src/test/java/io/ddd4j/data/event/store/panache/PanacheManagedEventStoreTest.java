package io.ddd4j.data.event.store.panache;

import io.ddd4j.data.event.store.panache.PanacheEventStoreTest.OrderCreatedEvent;
import io.ddd4j.data.event.store.panache.PanacheEventStoreTest.TestAggregateRootId;
import javax.transaction.UserTransaction;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import io.quarkus.test.junit.QuarkusTest;
import javax.inject.Inject;
import javax.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证 Quarkus 的事务代理会在独立追加后恢复外层事务。 */
@QuarkusTest
class PanacheManagedEventStoreTest {

    @Inject
    EntityManager entityManager;

    @Inject
    UserTransaction transaction;

    @Test
    void independentAppendSurvivesRollbackOfSuspendedTransaction() throws Exception {
        TestAggregateRootId id = new TestAggregateRootId("order-panache-independent");
        OrderCreatedEvent event = new OrderCreatedEvent(id);
        PanacheEventStore store = PanacheEventStore.managed(entityManager);
        transaction.begin();
        try {
            store.append("Order", id, Collections.singletonList(event), 0);
            assertTrue(entityManager.isJoinedToTransaction());
        } finally {
            transaction.rollback();
        }
        PanacheTransactions.requiringNew(() -> {
            assertEquals(1, store.read("Order", id).size());
            assertEquals(event.getEventId(), store.read("Order", id).get(0).eventId());
            return null;
        });
    }
}
