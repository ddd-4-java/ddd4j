package io.ddd4j.data.mq.store.mybatisplus;

import com.google.common.collect.ImmutableMap;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import org.h2.tools.RunScript;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import lombok.Data;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class MybatisPlusMQStoreTest {
    @Test
    void mapperOwnsPaymentAndMessageTransaction() throws Exception {
        Instant now = Instant.parse("2026-12-12T01:00:00Z");
        MQDeliveryPolicy policy = new MQDeliveryPolicy(
                Duration.ofSeconds(30), 1, Duration.ofSeconds(1), Duration.ofSeconds(1), 0);
        MQOutboxRecord message = MQOutboxRecord.pending("one", "orders", "paid", ImmutableMap.of(), now);
        String schema = "/META-INF/ddd4j/mq-store/mysql/V2026_12_02_1__create_mq_delivery_tables.sql";
        try (SqlSession session = factory().openSession(false);
             InputStreamReader sql = new InputStreamReader(Objects.requireNonNull(
                     getClass().getResourceAsStream(schema)), StandardCharsets.UTF_8);
             java.sql.Statement ddl = session.getConnection().createStatement()) {
            RunScript.execute(session.getConnection(), sql);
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

    @Data
    @TableName("payment_receipt")
    static class Payment {
        @TableId
        private Long id;
    }

    interface PaymentMapper extends BaseMapper<Payment> {
    }

    private SqlSessionFactory factory() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        MybatisConfiguration config = new MybatisConfiguration(new Environment(
                "orders", new JdbcTransactionFactory(), source));
        config.addMapper(PaymentMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(config);
    }
}
