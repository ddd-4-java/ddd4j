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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityIdPath;
import io.ddd4j.core.ddd.event.EntityType;
import io.ddd4j.core.ddd.event.StringEntityType;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxSender;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import org.springframework.orm.jpa.JpaTransactionManager;
import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.PublishResult;
import io.ddd4j.mq.integration.ReliableEventWriter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.h2.jdbcx.JdbcConnectionPool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 使用真实 Spring 事务和 Hibernate 验证可靠写入、派发及资源所有权。
 */
class SpringMQDeliveryIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final RootId ROOT = new RootId("order-1");
    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();

    // H2 2.4 的 IN 检查约束会引用建表会话，必须让物理连接存活到本次测试结束。
    private final JdbcConnectionPool dataSource =
            JdbcConnectionPool.create("jdbc:h2:mem:" + UUID.randomUUID(), "sa", "");

    @AfterEach
    void disposeDataSource() {
        dataSource.dispose();
    }

    @Test
    void writerMustRollbackWithCallerAndCommitWithCaller() {
        EntityManagerFactory entityManagerFactory = entityManagerFactory();
        PlatformTransactionManager transactionManager = new JpaTransactionManager(entityManagerFactory);
        SpringIntegrationEventWriter writer = new SpringIntegrationEventWriter(
                entityManagerFactory, transactionManager, MAPPER);
        IntegrationEventEnvelope event = envelope();

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            writer.append(event, "catalog.orders", NOW);
            throw new IllegalStateException("business rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("business rollback");
        assertThat(findOutbox(entityManagerFactory, event.eventId())).isNull();

        assertThat(writer.append(event, "catalog.orders", NOW)).isEqualTo(PublishResult.STORED_FOR_RETRY);
        OutboxRecordEntity stored = findOutbox(entityManagerFactory, event.eventId());
        assertThat(stored).isNotNull();
        assertThat(stored.getStatus()).isEqualTo(MQOutboxStatus.PENDING);
        entityManagerFactory.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void springConfigurationMustDispatchAndCloseOwnedEntityManagers(boolean hasApplicationMapper) throws Exception {
        LocalContainerEntityManagerFactoryBean factoryBean = entityManagerFactoryBean(dataSource);
        EntityManagerFactory actualFactory = factoryBean.getObject();
        TrackingEntityManagerFactory trackingFactory = new TrackingEntityManagerFactory(actualFactory);
        PlatformTransactionManager transactionManager = new JpaTransactionManager(actualFactory);
        List<MQOutboxRecord> sent = new ArrayList<>();
        MQOutboxSender sender = sent::add;
        IntegrationEventEnvelope event = envelope();

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean("entityManagerFactory", EntityManagerFactory.class, () -> trackingFactory.proxy);
            context.registerBean("transactionManager", PlatformTransactionManager.class, () -> transactionManager);
            context.registerBean("outboxSender", MQOutboxSender.class, () -> sender);
            if (hasApplicationMapper) {
                context.registerBean("objectMapper", ObjectMapper.class,
                        () -> MAPPER.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));
            }
            context.register(EnableDelivery.class);
            context.refresh();

            ReliableEventWriter writer = context.getBean(ReliableEventWriter.class);
            SpringOutboxDispatcher dispatcher = context.getBean(SpringOutboxDispatcher.class);
            writer.append(event, "catalog.orders", NOW);
            assertThat(dispatcher.dispatch("worker-1", 10, NOW).published()).isEqualTo(1);

            assertThat(sent).hasSize(1);
            String payload = sent.get(0).payload();
            JsonNode timestamp = MAPPER.readTree(payload).path("occurredAt");
            if (hasApplicationMapper) {
                assertThat(timestamp.textValue()).isEqualTo(event.occurredAt().toString());
            } else {
                assertThat(timestamp.isNumber()).isTrue();
                assertThat(payload).contains("\"occurredAt\":1796205600.123456789");
            }
            assertThat(MAPPER.readValue(payload, IntegrationEventEnvelope.class)).isEqualTo(event);
            assertThat(findOutbox(actualFactory, event.eventId()).getStatus())
                    .isEqualTo(MQOutboxStatus.PUBLISHED);
            assertThat(trackingFactory.created.get()).isPositive();
            assertThat(trackingFactory.open.get()).isZero();
        } finally {
            factoryBean.destroy();
        }
    }

    private OutboxRecordEntity findOutbox(EntityManagerFactory factory, String messageId) {
        EntityManager entityManager = factory.createEntityManager();
        OutboxRecordEntity result = entityManager.createQuery(
                        "select e from OutboxRecordEntity e where e.messageId = :messageId", OutboxRecordEntity.class)
                .setParameter("messageId", messageId).getResultList().stream().findFirst().orElse(null);
        entityManager.close();
        return result;
    }

    private static IntegrationEventEnvelope envelope() {
        return IntegrationEventEnvelope.builder()
                .fromDomainEvent(new TestDomainEvent(ROOT))
                .eventType("catalog.trade-order-placed")
                .schemaVersion(1)
                .tenantId("tenant-a")
                .payload(MAPPER.createObjectNode().put("orderNo", "A-1"))
                .build();
    }

    private EntityManagerFactory entityManagerFactory() {
        LocalContainerEntityManagerFactoryBean factoryBean = entityManagerFactoryBean(dataSource);
        return factoryBean.getObject();
    }

    private static LocalContainerEntityManagerFactoryBean entityManagerFactoryBean(JdbcConnectionPool dataSource) {
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("io.ddd4j.data.mq.store.jpa");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
        factoryBean.afterPropertiesSet();
        return factoryBean;
    }

    /**
     * 测试用领域事件。
     */
    private static final class TestDomainEvent extends DomainEvent<RootId> {
        private TestDomainEvent(RootId rootId) {
            super(new EntityIdPath(rootId));
        }

        @Override
        public ZonedDateTime getEventTimestamp() {
            return NOW.plusNanos(123456789).atZone(ZoneOffset.UTC);
        }
    }

    /**
     * 测试用聚合根标识。
     */
    private static final class RootId implements AggregateRootId {
        private static final EntityType TYPE = new StringEntityType("Order");
        private final String value;

        private RootId(String value) {
            this.value = value;
        }

        @Override
        public EntityType getType() {
            return TYPE;
        }

        @Override
        public String asString() {
            return value;
        }

        @Override
        public String asTypedString() {
            return TYPE.asString() + ":" + value;
        }
    }

    /**
     * 通过真实 @Import 路径启用可靠投递装配。
     */
    @Configuration(proxyBeanMethods = false)
    @Import(SpringMQDeliveryConfig.class)
    static class EnableDelivery {
    }

    /**
     * 跟踪 dispatcher 创建的实体管理器，确认其均在派发后关闭。
     */
    private static final class TrackingEntityManagerFactory implements InvocationHandler {
        private final EntityManagerFactory delegate;
        private final EntityManagerFactory proxy;
        private final AtomicInteger created = new AtomicInteger();
        private final AtomicInteger open = new AtomicInteger();

        private TrackingEntityManagerFactory(EntityManagerFactory delegate) {
            this.delegate = delegate;
            this.proxy = (EntityManagerFactory) Proxy.newProxyInstance(
                    EntityManagerFactory.class.getClassLoader(),
                    new Class<?>[]{EntityManagerFactory.class}, this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if ("createEntityManager".equals(method.getName())) {
                created.incrementAndGet();
                open.incrementAndGet();
                EntityManager entityManager = (EntityManager) method.invoke(delegate, args);
                return entityManagerProxy(entityManager);
            }
            return method.invoke(delegate, args);
        }

        private EntityManager entityManagerProxy(EntityManager entityManager) {
            InvocationHandler handler = new InvocationHandler() {
                private boolean closed;

                @Override
                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                    if ("close".equals(method.getName()) && !closed) {
                        closed = true;
                        open.decrementAndGet();
                    }
                    return method.invoke(entityManager, args);
                }
            };
            return (EntityManager) Proxy.newProxyInstance(EntityManager.class.getClassLoader(),
                    new Class<?>[]{EntityManager.class}, handler);
        }
    }
}
