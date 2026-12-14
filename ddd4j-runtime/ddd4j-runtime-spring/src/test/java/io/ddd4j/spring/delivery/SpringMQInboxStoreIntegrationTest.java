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

import io.ddd4j.data.event.store.jpa.entity.ProjectionPositionEntity;
import io.ddd4j.mq.delivery.MQInboxProcessor;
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
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SpringMQInboxStoreIntegrationTest {

    /**
     * 参与收件箱去重的测试消费者标识。
     */
    private static final String CONSUMER = "order-consumer";
    /**
     * 重复投递时保持不变的消息标识。
     */
    private static final String MESSAGE = "message-1";
    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    /**
     * 为相互独立的测试事务提供实体管理器的工厂。
     */
    private EntityManagerFactory entityManagerFactory;
    /**
     * 为消费业务和去重标记划定同一提交边界的事务模板。
     */
    private TransactionTemplate transactionTemplate;
    /**
     * 与测试事务关联的 Spring 收件箱存储。
     */
    private SpringMQInboxStore store;

    /**
     * 为本轮用例建立隔离的数据库访问环境。
     */
    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("io.ddd4j.data.mq.store.jpa");
        factoryBean.setPersistenceUnitPostProcessors(
                unit -> unit.addManagedClassName(ProjectionPositionEntity.class.getName()));
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
        factoryBean.afterPropertiesSet();
        entityManagerFactory = factoryBean.getObject();
        transactionTemplate = new TransactionTemplate(new JpaTransactionManager(entityManagerFactory));
        store = new SpringMQInboxStore(entityManagerFactory);
    }

    /**
     * 关闭本轮测试创建的实体管理器工厂。
     */
    @AfterEach
    void tearDown() {
        entityManagerFactory.close();
    }

    /**
     * 在消费事务外使用收件箱会被拒绝。
     */
    @Test
    void rejectsUseOutsideConsumerTransaction() {
        assertThatThrownBy(() -> store.recordIfAbsent(CONSUMER, MESSAGE, NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("transaction");
    }

    /**
     * 业务变更和去重标记只提交一次，重复消息跳过处理。
     */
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

    /**
     * 消费失败时回滚去重标记及业务状态。
     */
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

    /**
     * 在收件箱事务中更新业务进度并记录调用次数。
     *
     * @param position 本次测试保存的业务或消费位置
     * @param calls    记录实际执行业务更新次数的计数器
     */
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

    /**
     * 从数据库核对消费端业务进度。
     *
     * @return 已提交的业务位置
     */
    private long businessPosition() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, CONSUMER);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }

    /**
     * 检查事务结束后去重记录是否仍可读取。
     *
     * @return 数据库中存在已提交标记时为 {@code true}
     */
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
