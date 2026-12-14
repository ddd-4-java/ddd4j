package io.ddd4j.data.mq.store.jpa;

import com.google.common.collect.ImmutableMap;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.message.MessageHeaders;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.Persistence;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用 MySQL 正式表结构验证 JPA 对收件记录和待投递消息的读写。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class JpaMQStoreMysqlIT {
    /**
     * 运行数据库契约用例的 MySQL 容器。
     */
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("db/migration/V2026_12_02_1__create_mq_delivery_tables.sql");

    /**
     * JPA 与 JDBC 使用同一套消息表结构读写。
     */
    @Test
    void jpaReadsAndWritesTheSameSchemaAsJdbc() {
        Instant now = Instant.parse("2026-12-02T10:00:00Z");
        EntityManagerFactory factory = Persistence.createEntityManagerFactory("ddd4j-data-mq-store-test", ImmutableMap.of(
                "javax.persistence.jdbc.driver", "com.mysql.cj.jdbc.Driver",
                "javax.persistence.jdbc.url", MYSQL.getJdbcUrl(),
                "javax.persistence.jdbc.user", MYSQL.getUsername(),
                "javax.persistence.jdbc.password", MYSQL.getPassword(),
                "hibernate.dialect", "org.hibernate.dialect.MySQLDialect",
                "hibernate.hbm2ddl.auto", "none"));
        try {
            EntityManager entityManager = factory.createEntityManager();
            try {
                JpaMQInboxStore inbox = new JpaMQInboxStore(entityManager);
                JpaMQOutboxStore outbox = new JpaMQOutboxStore(entityManager);
                entityManager.getTransaction().begin();
                try {
                    outbox.append(MQOutboxRecord.pending("mysql-msg", "orders", "订单", ImmutableMap.of(
                            MessageHeaders.HEADER_TENANT_ID, "tenant-a"), now));
                    assertThat(inbox.recordIfAbsent("worker", "mysql-msg", now)).isTrue();
                    assertThat(inbox.recordIfAbsent("worker", "mysql-msg", now)).isFalse();
                    entityManager.getTransaction().commit();
                } finally {
                    if (entityManager.getTransaction().isActive()) {
                        entityManager.getTransaction().rollback();
                    }
                }
                assertThat(outbox.claim("publisher", now, 10, MQDeliveryPolicy.productionDefault())).hasSize(1);
                assertThat(outbox.markPublished("mysql-msg", "publisher", now)).isTrue();
                Object[] row = (Object[]) entityManager.createNativeQuery("select id, status, tenant_id, updated_time from ddd4j_mq_outbox where msg_id = 'mysql-msg'\n").getSingleResult();
                assertThat(((Number) row[0]).longValue()).isPositive();
                assertThat(((Number) row[1]).intValue()).isEqualTo(2);
                assertThat(row[2]).isEqualTo("tenant-a");
                assertThat(row[3]).isNotNull();
            } finally {
                entityManager.close();
            }
        } finally {
            factory.close();
        }
    }
}
