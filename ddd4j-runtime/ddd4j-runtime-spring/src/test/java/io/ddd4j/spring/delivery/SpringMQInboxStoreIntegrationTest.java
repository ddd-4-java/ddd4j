/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.spring.delivery;

import io.ddd4j.data.projection.jpa.entity.ProjectionPositionEntity;
import io.ddd4j.mq.delivery.MQInboxProcessor;
import io.ddd4j.data.mq.store.jpa.entity.InboxRecordEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 Spring Inbox 参与现有消费事务，而不是独立提交去重标记。
 */
class SpringMQInboxStoreIntegrationTest {

    private static final String CONSUMER = "order-consumer";
    private static final String MESSAGE = "message-1";
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    private EntityManagerFactory entityManagerFactory;
    private TransactionTemplate transactionTemplate;
    private SpringMQInboxStore store;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("io.ddd4j.data.mq.store.jpa", "io.ddd4j.data.projection.jpa");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
        factoryBean.afterPropertiesSet();
        entityManagerFactory = factoryBean.getObject();
        transactionTemplate = new TransactionTemplate(new JpaTransactionManager(entityManagerFactory));
        store = new SpringMQInboxStore(entityManagerFactory);
    }

    @AfterEach
    void tearDown() {
        entityManagerFactory.close();
    }

    @Test
    void rejectsUseOutsideConsumerTransaction() {
        assertThatThrownBy(() -> store.recordIfAbsent(CONSUMER, MESSAGE, NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("transaction");
    }

    @Test
    void commitsBusinessAndMarkerOnceAndSkipsDuplicate() {
        MQInboxProcessor processor = new MQInboxProcessor(store, CONSUMER);
        AtomicInteger businessCalls = new AtomicInteger();

        Boolean first = transactionTemplate.execute(status -> processor.process(MESSAGE, NOW,
                () -> updateBusiness(1L, businessCalls)));
        Boolean duplicate = transactionTemplate.execute(status -> processor.process(MESSAGE, NOW,
                () -> updateBusiness(2L, businessCalls)));

        assertThat(first).isTrue();
        assertThat(duplicate).isFalse();
        assertThat(businessCalls).hasValue(1);
        assertThat(businessPosition()).isEqualTo(1L);
        assertThat(inboxExists()).isTrue();
    }

    @Test
    void failedBusinessRollsBackMarkerAndBusinessState() {
        MQInboxProcessor processor = new MQInboxProcessor(store, CONSUMER);

        assertThatThrownBy(() -> transactionTemplate.execute(status -> processor.process(MESSAGE, NOW, () -> {
            updateBusiness(7L, new AtomicInteger());
            throw new IllegalStateException("consumer failed");
        }))).isInstanceOf(IllegalStateException.class).hasMessage("consumer failed");

        assertThat(businessPosition()).isEqualTo(-1L);
        assertThat(inboxExists()).isFalse();
    }

    private void updateBusiness(long position, AtomicInteger calls) {
        calls.incrementAndGet();
        EntityManager entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, CONSUMER);
        if (Objects.isNull(entity)) {
            entityManager.persist(new ProjectionPositionEntity(CONSUMER, position));
        } else {
            entity.setNextEventNumber(position);
        }
        entityManager.flush();
    }

    private long businessPosition() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, CONSUMER);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }

    private boolean inboxExists() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        boolean exists = !entityManager.createQuery("""
                        select e.id from InboxRecordEntity e where e.consumerId = :consumerId and e.messageId = :messageId
                        """, Long.class)
                .setParameter("consumerId", CONSUMER).setParameter("messageId", MESSAGE)
                .getResultList().isEmpty();
        entityManager.close();
        return exists;
    }
}
