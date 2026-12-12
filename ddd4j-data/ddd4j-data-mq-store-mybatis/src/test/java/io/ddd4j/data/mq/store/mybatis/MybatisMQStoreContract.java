package io.ddd4j.data.mq.store.mybatis;

import java.util.stream.Collectors;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQInboxStore;
import io.ddd4j.mq.delivery.MQOutboxDispatcher;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStore;
import io.ddd4j.mq.message.MessageHeaders;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** H2、MySQL、PostgreSQL 共用的事务、去重与条件领取契约。 */
abstract class MybatisMQStoreContract {
    static final String SCHEMA = "META-INF/ddd4j/mq-store/mysql/V2026_12_02_1__create_mq_delivery_tables.sql";
    private static final Instant NOW = Instant.parse("2026-12-12T03:00:00.123Z");
    private static final MQDeliveryPolicy POLICY = new MQDeliveryPolicy(
            Duration.ofSeconds(30), 2, Duration.ofSeconds(1), Duration.ofSeconds(1), 0);
    private DataSource dataSource;
    private Connection business;
    private SqlSessionFactory factory;
    private SqlSession session;
    private MQOutboxStore outbox;
    private MQInboxStore inbox;

    abstract DataSource dataSource() throws SQLException;

    void createSchema(Connection connection) throws Exception {
        // 真实数据库在临时容器的初始化阶段建表。
    }

    @BeforeEach
    void open() throws Exception {
        dataSource = dataSource();
        business = dataSource.getConnection();
        createSchema(business);
        try (Statement setup = business.createStatement()) {
            setup.execute("create table if not exists payment_receipt (payment_id varchar(128) primary key)");
            setup.executeUpdate("delete from payment_receipt");
            setup.executeUpdate("delete from ddd4j_mq_outbox");
            setup.executeUpdate("delete from ddd4j_mq_inbox");
        }
        business.setAutoCommit(false);
        factory = new SqlSessionFactoryBuilder().build(new Configuration(
                new Environment("orders", new JdbcTransactionFactory(), dataSource)));
        session = factory.openSession(business);
        outbox = new MybatisMQOutboxStore(session);
        inbox = new MybatisMQInboxStore(session);
    }

    @AfterEach
    void close() {
        if (Objects.nonNull(session)) {
            session.close();
        }
    }

    @Test
    void paymentOutboxAndInboxShareCallerCommitAndRollback() throws SQLException {
        writePayment();
        outbox.append(message("one", NOW));
        assertTrue(inbox.recordIfAbsent("billing", "one", NOW));
        assertTrue(outbox.claim("other", NOW, 1, POLICY).isEmpty());
        session.rollback();
        assertEquals(0, countPayments());
        assertTrue(outbox.claim("other", NOW, 1, POLICY).isEmpty());

        writePayment();
        outbox.append(message("one", NOW));
        assertTrue(inbox.recordIfAbsent("billing", "one", NOW));
        session.commit();
        assertEquals(1, countPayments());
        assertFalse(inbox.recordIfAbsent("billing", "one", NOW));
        assertTrue(inbox.recordIfAbsent("shipping", "one", NOW));
        session.commit();
        assertEquals("one", outbox.claim("dispatcher", NOW, 1, POLICY).get(0).messageId());
    }

    @Test
    void tenantIsAuditedAndDoesNotChangeGlobalIdentityOrInboxDeduplication() throws SQLException {
        outbox.append(MQOutboxRecord.pending("tenant-message", "payments", "支付",
                ImmutableMap.of(MessageHeaders.HEADER_TENANT_ID, "tenant-a"), NOW));
        ThreadContext.set(ContextConstants.TENANT_ID, "tenant-a");
        try {
            assertTrue(inbox.recordIfAbsent("billing", "tenant-message", NOW));
            ThreadContext.set(ContextConstants.TENANT_ID, "tenant-b");
            assertFalse(inbox.recordIfAbsent("billing", "tenant-message", NOW));
        } finally {
            ThreadContext.remove(ContextConstants.TENANT_ID);
        }
        session.commit();

        try (Statement query = business.createStatement()) {
            try (ResultSet stored = query.executeQuery("select o.tenant_id, i.tenant_id, o.status, o.created_by, i.updated_by, o.updated_time\nfrom ddd4j_mq_outbox o join ddd4j_mq_inbox i on o.msg_id = i.msg_id\nwhere o.msg_id = 'tenant-message' and i.consumer_id = 'billing'\n")) {
                assertTrue(stored.next());
                assertEquals("tenant-a", stored.getString(1));
                assertEquals("tenant-a", stored.getString(2));
                assertEquals(0, stored.getInt(3));
                assertEquals(0L, stored.getLong(4));
                assertEquals(0L, stored.getLong(5));
                assertNull(stored.getObject(6));
            }
            query.executeUpdate("update ddd4j_mq_outbox set deleted = 1 where msg_id = 'tenant-message'");
            query.executeUpdate("update ddd4j_mq_inbox set deleted = 1 where msg_id = 'tenant-message'");
        }
        session.commit(true);
        assertTrue(outbox.claim("dispatcher", NOW, 5, POLICY).isEmpty());
        assertFalse(inbox.recordIfAbsent("billing", "tenant-message", NOW));
    }

    @Test
    void autoCommitIsRejectedBeforeWritingEitherRecord() throws SQLException {
        business.setAutoCommit(true);
        assertThrows(IllegalStateException.class, () -> outbox.append(message("one", NOW)));
        assertThrows(IllegalStateException.class, () -> inbox.recordIfAbsent("billing", "one", NOW));
        assertTrue(outbox.claim("dispatcher", NOW, 1, POLICY).isEmpty());
        assertFalse(business.isClosed());
    }

    @Test
    void onlyCurrentOwnerCanCompleteTheLeaseAndFutureMessagesWait() throws SQLException {
        outbox.append(message("one", NOW));
        outbox.append(message("later", NOW.plusSeconds(90)));
        session.commit();
        List<MQOutboxRecord> first = outbox.claim("first", NOW, 10, POLICY);
        assertEquals(1, first.size());
        assertEquals(message("one", NOW).headers(), first.get(0).headers());
        assertEquals("已支付", first.get(0).payload());
        assertEquals(NOW, first.get(0).availableAt());
        assertEquals(NOW.plusSeconds(30), first.get(0).leaseUntil());
        assertEquals(1, first.get(0).attempts());
        assertTrue(outbox.claim("second", NOW.plusSeconds(30), 10, POLICY).isEmpty());
        Instant takeover = NOW.plusSeconds(31);
        assertFalse(outbox.markPublished("one", "first", takeover));
        assertEquals(2, outbox.claim("second", takeover, 10, POLICY).get(0).attempts());
        assertFalse(outbox.reschedule("one", "first", takeover, "obsolete", POLICY));
        assertFalse(outbox.markPublished("one", "first", takeover));
        assertTrue(outbox.markPublished("one", "second", takeover.plusSeconds(30)));
        assertFalse(outbox.replay("one", NOW));
        assertTrue(outbox.claim("third", takeover, 10, POLICY).isEmpty());
    }

    @Test
    void retryDeadLetterAndReplayUseCoreDispatcherPolicy() throws SQLException {
        outbox.append(message("one", NOW));
        session.commit();
        MQOutboxDispatcher failing = new MQOutboxDispatcher(outbox, record -> {
            throw new IllegalArgumentException("broker unavailable");
        }, POLICY);
        failing.dispatch("worker", 1, NOW);
        assertTrue(outbox.claim("worker", NOW, 1, POLICY).isEmpty());
        failing.dispatch("worker", 1, NOW.plusSeconds(1));
        assertTrue(outbox.claim("worker", NOW.plusSeconds(32), 1, POLICY).isEmpty());
        assertTrue(outbox.replay("one", NOW.plusSeconds(40)));
        assertFalse(outbox.replay("one", NOW));
        MQOutboxRecord replay = outbox.claim("worker", NOW.plusSeconds(40), 1, POLICY).get(0);
        assertEquals(1, replay.attempts());
        assertNull(replay.lastError());
        assertTrue(outbox.markPublished("one", "worker", NOW.plusSeconds(40)));
    }

    @Test
    void competingDispatchersClaimTheMessageOnce() throws Exception {
        outbox.append(message("one", NOW));
        session.commit();
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> one = workers.submit(() -> concurrentClaim("one", ready, start));
            Future<Integer> two = workers.submit(() -> concurrentClaim("two", ready, start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(1, one.get(15, TimeUnit.SECONDS) + two.get(15, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            workers.shutdownNow();
        }
    }

    @Test
    void concurrentDuplicateKeepsTheConsumerTransactionUsable() throws Exception {
        assertTrue(inbox.recordIfAbsent("billing", "one", NOW));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch started = new CountDownLatch(1);
        try {
            Future<Boolean> duplicate = worker.submit(() -> {
                try (SqlSession consumer = factory.openSession(false)) {
                    MQInboxStore second = new MybatisMQInboxStore(consumer);
                    assertTrue(second.recordIfAbsent("billing", "before-duplicate", NOW));
                    started.countDown();
                    boolean first = second.recordIfAbsent("billing", "one", NOW);
                    assertTrue(second.recordIfAbsent("billing", "two", NOW));
                    consumer.commit();
                    return first;
                }
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            session.commit();
            assertFalse(duplicate.get(15, TimeUnit.SECONDS));
            assertFalse(inbox.recordIfAbsent("billing", "before-duplicate", NOW));
            assertFalse(inbox.recordIfAbsent("billing", "two", NOW));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void invalidConsumerDataIsPropagatedAndCanBeRetriedAfterRollback() throws SQLException {
        assertThrows(IllegalStateException.class,
                () -> inbox.recordIfAbsent(com.google.common.base.Strings.repeat("c", 129), "one", NOW));
        session.rollback();
        assertTrue(inbox.recordIfAbsent("billing", "one", NOW));
        session.commit();
    }

    @Test
    void corruptHeadersRollBackEveryClaimInTheBatch() throws SQLException {
        outbox.append(message("a", NOW));
        outbox.append(message("b", NOW));
        try (Statement sql = business.createStatement()) {
            sql.executeUpdate("update ddd4j_mq_outbox set message_headers='{' where msg_id='b'");
            session.commit(true);
            assertThrows(RuntimeException.class, () -> outbox.claim("worker", NOW, 2, POLICY));
            sql.executeUpdate("update ddd4j_mq_outbox set message_headers=null where msg_id='b'");
            session.commit(true);
        }
        List<MQOutboxRecord> claimed = outbox.claim("worker", NOW, 2, POLICY);
        assertEquals(ImmutableList.of("a", "b"), claimed.stream().map(MQOutboxRecord::messageId).collect(Collectors.toList()));
        assertTrue(claimed.stream().allMatch(record -> record.attempts() == 1));
    }

    private int concurrentClaim(String owner, CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        assertTrue(start.await(10, TimeUnit.SECONDS));
        return outbox.claim(owner, NOW, 1, POLICY).size();
    }

    private void writePayment() throws SQLException {
        try (Statement sql = business.createStatement()) {
            sql.executeUpdate("insert into payment_receipt(payment_id) values ('one')");
        }
    }

    private int countPayments() throws SQLException {
        try (Connection observer = dataSource.getConnection(); Statement sql = observer.createStatement();
             ResultSet rows = sql.executeQuery("select count(*) from payment_receipt")) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private static MQOutboxRecord message(String id, Instant when) {
        return MQOutboxRecord.pending(id, "payments", "已支付", ImmutableMap.of("tenant", "门店 A"), when);
    }
}
