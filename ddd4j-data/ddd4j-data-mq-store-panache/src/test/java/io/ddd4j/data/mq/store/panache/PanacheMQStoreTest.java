package io.ddd4j.data.mq.store.panache;

import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 在托管事务中校验 Panache 消息写入与业务写入共同回滚。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@QuarkusTest
class PanacheMQStoreTest {
    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-12T01:00:00Z");
    /**
     * 测试派发器使用的租约与重试策略。
     */
    private static final MQDeliveryPolicy POLICY = new MQDeliveryPolicy(
            Duration.ofSeconds(30), 1, Duration.ofSeconds(1), Duration.ofSeconds(1), 0);

    /**
     * 负责消费去重的收件箱。
     */
    @Inject
    PanacheMQInboxStore inbox;
    /**
     * 记录待发消息并参与业务事务的发件箱。
     */
    @Inject
    PanacheMQOutboxStore outbox;

    /**
     * 缺少业务事务时拒绝写入，回滚时撤销两类记录。
     */
    @Test
    void requiresBusinessTransactionAndRollsBackBothWrites() {
        MQOutboxRecord order = MQOutboxRecord.pending("order", "orders", "paid", Map.of(), NOW);
        assertThrows(IllegalStateException.class, () -> outbox.append(order));
        assertThrows(IllegalStateException.class, () -> inbox.recordIfAbsent("orders", "order", NOW));
        QuarkusTransaction.begin();
        try {
            outbox.append(order);
            assertTrue(inbox.recordIfAbsent("orders", "order", NOW));
            assertTrue(outbox.claim("early", NOW, 1, POLICY).isEmpty());
        } finally {
            QuarkusTransaction.rollback();
        }
        assertTrue(outbox.claim("after", NOW, 1, POLICY).isEmpty());
        QuarkusTransaction.requiringNew().run(() -> {
            outbox.append(order);
            assertTrue(inbox.recordIfAbsent("orders", "order", NOW));
            assertFalse(inbox.recordIfAbsent("orders", "order", NOW));
        });
        QuarkusTransaction.begin();
        try {
            assertEquals("order", outbox.claim("sender", NOW, 1, POLICY).get(0).messageId());
            assertFalse(outbox.markPublished("order", "other", NOW));
            assertTrue(outbox.reschedule("order", "sender", NOW, "failed", POLICY));
        } finally {
            QuarkusTransaction.rollback();
        }
        assertTrue(outbox.replay("order", NOW));
        assertEquals(1, outbox.claim("retry", NOW, 1, POLICY).size());
        assertTrue(outbox.markPublished("order", "retry", NOW));
        assertTrue(outbox.claim("done", NOW.plusSeconds(60), 1, POLICY).isEmpty());
    }
}
