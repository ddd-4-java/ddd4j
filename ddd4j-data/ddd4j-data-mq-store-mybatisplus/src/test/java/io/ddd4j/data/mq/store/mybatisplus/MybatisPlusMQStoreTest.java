package io.ddd4j.data.mq.store.mybatisplus;

import com.google.common.collect.ImmutableMap;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.data.mq.store.mybatis.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.mapper.InboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.mapper.OutboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.query.InboxRecordQuery;
import io.ddd4j.data.mq.store.mybatis.query.OutboxRecordQuery;
import io.ddd4j.data.mq.store.mybatis.repository.impl.MybatisInboxRecordRepositoryImpl;
import io.ddd4j.data.mq.store.mybatis.repository.impl.MybatisOutboxRecordRepositoryImpl;
import io.ddd4j.data.mq.store.mybatisplus.repository.impl.MybatisPlusInboxRecordRepositoryImpl;
import io.ddd4j.data.mq.store.mybatisplus.repository.impl.MybatisPlusOutboxRecordRepositoryImpl;
import io.ddd4j.data.mybatis.transaction.MybatisTransactions;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import lombok.Data;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证支付记录和收发消息使用同一个 Plus 业务会话提交或回滚。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class MybatisPlusMQStoreTest {
    /**
     * 两种 Mapper 框架都必须复用基础行映射，且不允许通过业务 CRUD 抹除投递状态。
     */
    @Test
    void bothMapperRepositoriesPreserveProtocolAndTransactionScope() {
        try (SqlSession session = factory().openSession(false)) {
            MybatisTransactions<InboxRecordMapper> inbox = new MybatisTransactions<>(session, InboxRecordMapper.class);
            OutboxRecordMapper outbox = new MybatisTransactions<>(session, OutboxRecordMapper.class).transactionMapper();
            MybatisInboxRecordRepositoryImpl nativeInbox = new MybatisInboxRecordRepositoryImpl(inbox);
            MybatisPlusInboxRecordRepositoryImpl plusInbox = new MybatisPlusInboxRecordRepositoryImpl(inbox);
            MybatisOutboxRecordRepositoryImpl nativeOutbox = new MybatisOutboxRecordRepositoryImpl(outbox);
            MybatisPlusOutboxRecordRepositoryImpl plusOutbox = new MybatisPlusOutboxRecordRepositoryImpl(outbox);
            InboxRecordEntity row = new InboxRecordEntity();
            row.setConsumerId("billing");
            row.setMessageId("order-paid");
            assertEquals("billing", nativeInbox.toModel(row).getConsumerId());
            assertEquals("order-paid", plusInbox.toModel(row).getMessageId());
            assertThrows(UnsupportedOperationException.class, () -> nativeInbox.deleteDataById(1L));
            assertThrows(UnsupportedOperationException.class, () -> plusInbox.deleteDataById(1L));
            assertThrows(UnsupportedOperationException.class, () -> nativeOutbox.deleteById(1L));
            assertThrows(UnsupportedOperationException.class, () -> plusOutbox.deleteById(1L));
            assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repositoryForQuery(InboxRecordQuery.class));
            assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repositoryForQuery(OutboxRecordQuery.class));
        }
    }

    /**
     * 支付和消息记录使用业务 Mapper 所在的事务。
     *
     * @throws Exception 访问支付和消息记录所在的测试数据库失败时
     */
    @Test
    void mapperOwnsPaymentAndMessageTransaction() throws Exception {
        Instant now = Instant.parse("2026-12-12T01:00:00Z");
        MQDeliveryPolicy policy = new MQDeliveryPolicy(
                Duration.ofSeconds(30), 1, Duration.ofSeconds(1), Duration.ofSeconds(1), 0);
        MQOutboxRecord message = MQOutboxRecord.pending("one", "orders", "paid", ImmutableMap.of(), now);
        try (SqlSession session = factory().openSession(false);
             java.sql.Statement ddl = session.getConnection().createStatement()) {
            createMessageTables(session);
            ddl.execute("CREATE TABLE payment_receipt (id BIGINT PRIMARY KEY)");
            PaymentMapper payments = session.getMapper(PaymentMapper.class);
            MybatisPlusMQInboxStore inbox = new MybatisPlusMQInboxStore(payments);
            MybatisPlusMQOutboxStore outbox = new MybatisPlusMQOutboxStore(payments);
            Payment payment = new Payment();
            payment.setId(1L);
            payments.insert(payment);
            outbox.append(message);
            assertTrue(inbox.recordIfAbsent("consumer", "one", now));
            session.rollback();
            assertNull(payments.selectById(1L));
            assertTrue(outbox.claim("worker", now, 1, policy).isEmpty());
            payments.insert(payment);
            outbox.append(message);
            assertTrue(inbox.recordIfAbsent("consumer", "one", now));
            session.commit();
            assertFalse(inbox.recordIfAbsent("consumer", "one", now));
            assertEquals("one", outbox.claim("worker", now, 1, policy).get(0).messageId());
            assertTrue(outbox.reschedule("one", "worker", now, "failed", policy));
            assertTrue(outbox.replay("one", now));
            assertEquals(1, outbox.claim("retry", now, 1, policy).size());
            assertTrue(outbox.markPublished("one", "retry", now));
        }
    }

    /**
     * 领取方切换后，旧持有者不能确认或重排消息，消息头必须完整恢复。
     *
     * @throws Exception 无法初始化测试数据库时抛出
     */
    @Test
    void expiredLeaseCannotOverwriteNewOwner() throws Exception {
        Instant now = Instant.parse("2026-12-12T01:00:00Z");
        MQDeliveryPolicy policy = new MQDeliveryPolicy(
                Duration.ofSeconds(30), 3, Duration.ofSeconds(1), Duration.ofSeconds(1), 0);
        try (SqlSession session = factory().openSession(false)) {
            createMessageTables(session);
            MybatisPlusMQOutboxStore outbox = new MybatisPlusMQOutboxStore(session.getMapper(PaymentMapper.class));
            Map<String, String> headers = ImmutableMap.of("trace", "支付-01");
            outbox.append(MQOutboxRecord.pending("transfer", "orders", "paid", headers, now));
            session.commit();
            assertEquals(1, outbox.claim("old", now, 1, policy).size());
            assertTrue(outbox.claim("new", now.plusSeconds(30), 1, policy).isEmpty());
            Instant takeover = now.plusSeconds(31);
            MQOutboxRecord claimed = outbox.claim("new", takeover, 1, policy).get(0);
            assertEquals(ImmutableMap.of("trace", "支付-01", MQDeliveryHeaders.MESSAGE_ID, "transfer"), claimed.headers());
            assertEquals(2, claimed.attempts());
            assertEquals("new", claimed.leaseOwner());
            assertFalse(outbox.markPublished("transfer", "old", takeover));
            assertFalse(outbox.reschedule("transfer", "old", takeover, "late", policy));
            assertTrue(outbox.markPublished("transfer", "new", takeover));
        }
    }

    /**
     * 使用随模块发布的脚本初始化发件箱和收件箱。
     *
     * @param session 当前用例独享的数据库会话
     * @throws Exception 脚本读取或执行失败时抛出
     */
    private void createMessageTables(SqlSession session) throws Exception {
        String schema = "/META-INF/ddd4j/mq-store/mysql/V2026_12_02_1__create_mq_delivery_tables.sql";
        try (InputStreamReader sql = new InputStreamReader(Objects.requireNonNull(
                getClass().getResourceAsStream(schema)), StandardCharsets.UTF_8)) {
            RunScript.execute(session.getConnection(), sql);
        }
    }

    /**
     * 为当前用例建立独立的持久化工厂。
     *
     * @return 负责创建测试会话的工厂
     */
    private SqlSessionFactory factory() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        MybatisConfiguration config = new MybatisConfiguration(new Environment(
                "orders", new JdbcTransactionFactory(), source));
        config.addMapper(PaymentMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(config);
    }

    /**
     * 提供支付记录的写入入口和当前业务会话。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface PaymentMapper extends BaseMapper<Payment> {
    }

    /**
     * 支付记录，用于观察消息或事件写入与业务行的事务一致性。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @TableName("payment_receipt")
    static class Payment {
        /**
         * 当前测试记录的标识。
         */
        @TableId
        private Long id;
    }
}
