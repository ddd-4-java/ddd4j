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

/**
 * H2、MySQL、PostgreSQL 共用的事务、去重与条件领取契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
abstract class MybatisMQStoreContract {
    /**
     * 测试加载的消息表建表脚本资源路径。
     */
    static final String SCHEMA = "META-INF/ddd4j/mq-store/mysql/V2026_12_02_1__create_mq_delivery_tables.sql";
    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-12T03:00:00.123Z");
    /**
     * 测试派发器使用的租约与重试策略。
     */
    private static final MQDeliveryPolicy POLICY = new MQDeliveryPolicy(
            Duration.ofSeconds(30), 2, Duration.ofSeconds(1), Duration.ofSeconds(1), 0);
    /**
     * 当前用例访问业务表与消息表的数据源。
     */
    private DataSource dataSource;
    /**
     * 由业务方控制提交和回滚的数据库连接。
     */
    private Connection business;
    /**
     * 为消息存储提供会话的 MyBatis 工厂。
     */
    private SqlSessionFactory factory;
    /**
     * 与业务写入共用的 Mapper 会话。
     */
    private SqlSession session;
    /**
     * 记录待发消息并参与业务事务的发件箱。
     */
    private MQOutboxStore outbox;
    /**
     * 负责消费去重的收件箱。
     */
    private MQInboxStore inbox;

    /**
     * 提供消息表和支付表共用的数据库连接来源。
     *
     * @return 测试数据源
     * @throws SQLException 无法访问当前测试数据库时
     */
    abstract DataSource dataSource() throws SQLException;

    /**
     * 在指定连接上初始化支付及消息存储结构。
     *
     * @param connection 本次操作使用的数据库连接
     * @throws Exception 测试数据库初始化或消息事务操作失败时
     */
    void createSchema(Connection connection) throws Exception {
        // 真实数据库在临时容器的初始化阶段建表。
    }

    /**
     * 打开本次投递用例所需的会话和数据库资源。
     *
     * @throws Exception 测试数据库初始化或消息事务操作失败时
     */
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

    /**
     * 释放当前用例打开的会话与数据库资源。
     */
    @AfterEach
    void close() {
        if (Objects.nonNull(session)) {
            session.close();
        }
    }

    /**
     * 支付写入、发件箱和收件箱随调用方事务提交或回滚。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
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

    /**
     * 记录租户用于审计，消息标识和收件箱去重范围保持不变。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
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

    /**
     * 自动提交连接在写入任何记录前就被拒绝。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
    @Test
    void autoCommitIsRejectedBeforeWritingEitherRecord() throws SQLException {
        business.setAutoCommit(true);
        assertThrows(IllegalStateException.class, () -> outbox.append(message("one", NOW)));
        assertThrows(IllegalStateException.class, () -> inbox.recordIfAbsent("billing", "one", NOW));
        assertTrue(outbox.claim("dispatcher", NOW, 1, POLICY).isEmpty());
        assertFalse(business.isClosed());
    }

    /**
     * 只有有效租约的持有者能完成投递，未到期的消息继续等待。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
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

    /**
     * 重试、死信和重放遵循核心派发策略。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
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

    /**
     * 多个派发器竞争同一消息时仅有一个领取成功。
     *
     * @throws Exception 测试数据库初始化或消息事务操作失败时
     */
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

    /**
     * 并发重复登记后消费事务仍能继续使用。
     *
     * @throws Exception 测试数据库初始化或消息事务操作失败时
     */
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

    /**
     * 非法消费数据的错误向上传播，回滚后可重新处理。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
    @Test
    void invalidConsumerDataIsPropagatedAndCanBeRetriedAfterRollback() throws SQLException {
        assertThrows(IllegalStateException.class,
                () -> inbox.recordIfAbsent(com.google.common.base.Strings.repeat("c", 129), "one", NOW));
        session.rollback();
        assertTrue(inbox.recordIfAbsent("billing", "one", NOW));
        session.commit();
    }

    /**
     * 消息头损坏时回滚整批领取操作。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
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

    /**
     * 在统一起跑信号后与其他派发器竞争消息。
     *
     * @param owner 本轮领取使用的派发者标识
     * @param ready 记录参与竞争的任务是否已就绪的闭锁
     * @param start 允许所有竞争任务同时开始的信号
     * @return 当前任务实际领取的消息数
     * @throws InterruptedException 等待其他竞争者就绪时线程被中断
     */
    private int concurrentClaim(String owner, CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        assertTrue(start.await(10, TimeUnit.SECONDS));
        return outbox.claim(owner, NOW, 1, POLICY).size();
    }

    /**
     * 使用当前业务连接写入支付记录。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
    private void writePayment() throws SQLException {
        try (Statement sql = business.createStatement()) {
            sql.executeUpdate("insert into payment_receipt(payment_id) values ('one')");
        }
    }

    /**
     * 在数据库中核实支付记录是否随事务生效。
     *
     * @return 已经写入的支付记录数
     * @throws SQLException 无法访问当前测试数据库时
     */
    private int countPayments() throws SQLException {
        try (Connection observer = dataSource.getConnection(); Statement sql = observer.createStatement();
             ResultSet rows = sql.executeQuery("select count(*) from payment_receipt")) {
            rows.next();
            return rows.getInt(1);
        }
    }

    /**
     * 构造指定时刻可以领取的消息。
     *
     * @param id   测试消息的全局标识
     * @param when 消息首次可以领取的时间
     * @return 初始状态的发件箱记录
     */
    private static MQOutboxRecord message(String id, Instant when) {
        return MQOutboxRecord.pending(id, "payments", "已支付", ImmutableMap.of("tenant", "门店 A"), when);
    }
}
