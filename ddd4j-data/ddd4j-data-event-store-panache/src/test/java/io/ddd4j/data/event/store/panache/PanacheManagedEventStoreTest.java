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

    @Inject
    UserTransaction transaction;

    /**
     * 独立事务已追加的事件不受被挂起事务回滚影响。
     */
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
