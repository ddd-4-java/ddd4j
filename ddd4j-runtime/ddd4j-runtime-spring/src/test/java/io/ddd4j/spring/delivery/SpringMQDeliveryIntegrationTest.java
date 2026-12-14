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
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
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
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SpringMQDeliveryIntegrationTest {

    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    /**
     * 作为领域事件来源的测试聚合标识。
     */
    private static final RootId ROOT = new RootId("order-1");
    /**
     * 核对序列化契约所用的 JSON 映射器。
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();

    // H2 2.4 的 IN 检查约束会引用建表会话，必须让物理连接存活到本次测试结束。
    /**
     * 当前用例访问业务表与消息表的数据源。
     */
    private final JdbcConnectionPool dataSource =
            JdbcConnectionPool.create("jdbc:h2:mem:" + UUID.randomUUID(), "sa", "");

    /**
     * 释放 Spring 消息测试创建的数据源。
     */
    @AfterEach
    void disposeDataSource() {
        dataSource.dispose();
    }

    /**
     * 消息写入器与调用方同时提交或回滚。
     */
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

    /**
     * 校验 Spring 消息装配能完成派发并仅关闭自己创建的实体管理器。
     *
     * @param hasApplicationMapper 应用是否自行提供 JSON 映射器
     * @throws Exception 创建测试容器或执行消息派发失败时
     */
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

    /**
     * 按消息标识从持久化上下文回读投递进度。
     *
     * @param factory   本轮投影操作使用的实体管理器工厂
     * @param messageId 全局消息标识
     * @return 发件箱实体快照
     */
    private OutboxRecordEntity findOutbox(EntityManagerFactory factory, String messageId) {
        EntityManager entityManager = factory.createEntityManager();
        OutboxRecordEntity result = entityManager.createQuery(
                        "select e from OutboxRecordEntity e where e.messageId = :messageId", OutboxRecordEntity.class)
                .setParameter("messageId", messageId).getResultList().stream().findFirst().orElse(null);
        entityManager.close();
        return result;
    }

    /**
     * 为领域事件构造可对外传输的消息信封。
     *
     * @return 包含事件标识和协议元数据的集成事件
     */
    private static IntegrationEventEnvelope envelope() {
        return IntegrationEventEnvelope.builder()
                .fromDomainEvent(new TestDomainEvent(ROOT))
                .eventType("catalog.trade-order-placed")
                .schemaVersion(1)
                .tenantId("tenant-a")
                .payload(MAPPER.createObjectNode().put("orderNo", "A-1"))
                .build();
    }

    /**
     * 取得消息派发使用的实体管理器工厂。
     *
     * @return 用于跟踪资源释放的工厂
     */
    private EntityManagerFactory entityManagerFactory() {
        LocalContainerEntityManagerFactoryBean factoryBean = entityManagerFactoryBean(dataSource);
        return factoryBean.getObject();
    }

    /**
     * 将测试数据源装配为 Spring 管理的 JPA 工厂。
     *
     * @param dataSource 消息和业务持久化共用的数据源
     * @return 负责创建测试实体管理器的工厂 Bean
     */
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
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestDomainEvent extends DomainEvent<RootId> {
        /**
         * 将测试事件关联到来源聚合。
         *
         * @param rootId 来源聚合的标识
         */
        private TestDomainEvent(RootId rootId) {
            super(new EntityIdPath(rootId));
        }

        /**
         * 用带亚秒精度的固定时间验证事件时间传输。
         *
         * @return 本事件发生的 UTC 时间
         */
        @Override
        public ZonedDateTime getEventTimestamp() {
            return NOW.plusNanos(123456789).atZone(ZoneOffset.UTC);
        }
    }

    /**
     * 测试用聚合根标识。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class RootId implements AggregateRootId {
        /**
         * 组合类型化聚合标识所用的实体类型。
         */
        private static final EntityType TYPE = new StringEntityType("Order");
        /**
         * 用于标识往返转换的原始键值。
         */
        private final String value;

        /**
         * 为集成事件指定来源聚合的标识。
         *
         * @param value 测试聚合的标识值
         */
        private RootId(String value) {
            this.value = value;
        }

        /**
         * 读取标识所属的实体类型。
         *
         * @return 用于区分不同实体的类型
         */
        @Override
        public EntityType getType() {
            return TYPE;
        }

        /**
         * 读取不含类型前缀的实体键。
         *
         * @return 标识的业务值
         */
        @Override
        public String asString() {
            return value;
        }

        /**
         * 将实体类型和业务键组合为可持久化的标识。
         *
         * @return 带类型前缀的完整标识
         */
        @Override
        public String asTypedString() {
            return TYPE.asString() + ":" + value;
        }
    }

    /**
     * 通过真实 @Import 路径启用可靠投递装配。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Configuration(proxyBeanMethods = false)
    @Import(SpringMQDeliveryConfig.class)
    static class EnableDelivery {
    }

    /**
     * 跟踪 dispatcher 创建的实体管理器，确认其均在派发后关闭。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TrackingEntityManagerFactory implements InvocationHandler {
        /**
         * 实际提供持久化资源的实体管理器工厂。
         */
        private final EntityManagerFactory delegate;
        /**
         * 包装真实工厂以统计资源使用情况的代理。
         */
        private final EntityManagerFactory proxy;
        /**
         * 工厂累计创建的实体管理器数量。
         */
        private final AtomicInteger created = new AtomicInteger();
        /**
         * 尚未关闭的实体管理器数量。
         */
        private final AtomicInteger open = new AtomicInteger();

        /**
         * 代理真实工厂以记录实体管理器的创建和释放。
         *
         * @param delegate 负责创建真实实体管理器的工厂
         */
        private TrackingEntityManagerFactory(EntityManagerFactory delegate) {
            this.delegate = delegate;
            this.proxy = (EntityManagerFactory) Proxy.newProxyInstance(
                    EntityManagerFactory.class.getClassLoader(),
                    new Class<?>[]{EntityManagerFactory.class}, this);
        }

        /**
         * 将调用委托给真实工厂并跟踪新建实体管理器的关闭情况。
         *
         * @param proxy  当前实体管理器工厂的代理
         * @param method 需要委托的方法
         * @param args   传递给真实工厂的参数
         * @return 代理包装后的实体管理器或原方法结果
         * @throws Throwable 被代理方法抛出异常时
         */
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

        /**
         * 包装真实实体管理器并跟踪关闭操作。
         *
         * @param entityManager 当前持久化上下文的实体管理器
         * @return 供资源生命周期断言使用的代理
         */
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
