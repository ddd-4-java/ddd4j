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
package io.ddd4j.sample.app.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;
import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.ddd.event.EntityId;
import io.ddd4j.data.event.store.jpa.entity.ProjectionPositionEntity;
import io.ddd4j.data.event.store.jpa.repository.impl.EntityManagerProjectionPositionRepository;
import io.ddd4j.data.mq.store.jpa.JpaMQOutboxStore;
import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.mq.delivery.*;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.sample.app.CatalogService;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.client.command.TradeOrderItemCmd;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.repository.TradeOrderRepository;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.spring.delivery.SpringIntegrationEventWriter;
import io.ddd4j.spring.delivery.SpringMQInboxStore;
import io.ddd4j.spring.delivery.SpringOutboxDispatcher;
import io.ddd4j.spring.projection.SpringProjectionCommitter;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 真实 CatalogService、MySQL、Kafka、Outbox/Inbox 和条件投影的端到端验收。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class ReliableOrderEndToEndTest {

    /**
     * 本次订单、消息和投影归属的租户。
     */
    private static final String TENANT = "tenant-a";
    /**
     * 用于核对投影检查点的事件流。
     */
    private static final String STREAM = "reliable-order-projection";
    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    /**
     * 控制订单投递与重试时间的固定时钟。
     */
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    /**
     * 运行数据库契约用例的 MySQL 容器。
     */
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("ddd4j_reliable_order");

    /**
     * 用来验证真实发送确认和恢复行为的 Kafka 容器。
     */
    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.9.1"))
            .withTmpFs(ImmutableMap.of("/tmp/kafka-logs", "rw,size=512m,uid=1000,gid=1000",
                    "/opt/kafka/logs", "rw,size=128m,uid=1000,gid=1000"));

    /**
     * 用于核对真实消息路由和重新入队的 RabbitMQ 容器。
     */
    @Container
    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1.8-management");

    /**
     * 用于验证集成事件 JSON 的映射器。
     */
    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
    /**
     * 为相互独立的测试事务提供实体管理器的工厂。
     */
    private EntityManagerFactory entityManagerFactory;
    /**
     * 为消费业务和去重标记划定同一提交边界的事务模板。
     */
    private TransactionTemplate transactionTemplate;
    /**
     * 负责向测试主题投递消息的 Kafka 生产者。
     */
    private KafkaProducer<String, String> producer;
    /**
     * 订阅测试主题以核对消息内容的 Kafka 消费者。
     */
    private KafkaConsumer<String, String> consumer;
    /**
     * 端到端用例向队列收发消息的连接。
     */
    private Connection rabbitConnection;
    /**
     * 为本轮消息收发分配的独立主题。
     */
    private String topic;
    /**
     * 关联业务订单与投影行的订单号。
     */
    private String orderNo;

    /**
     * 为本轮订单投递分配独立的消息目标并初始化存储。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @BeforeEach
    void setUp() throws Exception {
        topic = "orders-" + UUID.randomUUID();
        orderNo = "O-" + UUID.randomUUID();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(),
                MYSQL.getUsername(), MYSQL.getPassword());
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("io.ddd4j.data.mq.store.jpa", "io.ddd4j.sample.app.integration");
        factoryBean.setPersistenceUnitPostProcessors(
                unit -> unit.addManagedClassName(ProjectionPositionEntity.class.getName()));
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
        factoryBean.afterPropertiesSet();
        entityManagerFactory = factoryBean.getObject();
        transactionTemplate = new TransactionTemplate(new JpaTransactionManager(entityManagerFactory));
        producer = producer(KAFKA.getBootstrapServers(), false);
        com.rabbitmq.client.ConnectionFactory rabbitFactory = new com.rabbitmq.client.ConnectionFactory();
        rabbitFactory.setHost(RABBIT.getHost());
        rabbitFactory.setPort(RABBIT.getAmqpPort());
        rabbitFactory.setUsername(RABBIT.getAdminUsername());
        rabbitFactory.setPassword(RABBIT.getAdminPassword());
        rabbitConnection = rabbitFactory.newConnection();
    }

    /**
     * 释放本轮订单投递使用的连接和持久化资源。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @AfterEach
    void tearDown() throws Exception {
        if (Objects.nonNull(rabbitConnection)) {
            rabbitConnection.close();
        }
        if (Objects.nonNull(consumer)) {
            consumer.close();
        }
        if (Objects.nonNull(producer)) {
            producer.close();
        }
        if (Objects.nonNull(entityManagerFactory)) {
            entityManagerFactory.close();
        }
    }

    /**
     * Kafka 重复投递下订单、发件箱、收件箱和投影只产生一次业务效果。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @Test
    void orderOutboxKafkaInboxAndProjectionCommitOnceAcrossDuplicateDelivery() throws Exception {
        catalogService().place(command());
        assertThat(orderCount()).isEqualTo(1L);
        assertThat(outbox().getStatus()).isEqualTo(MQOutboxStatus.PENDING);

        MQOutboxDispatchResult dispatched = dispatch(kafkaSender(producer), NOW);
        assertThat(dispatched.published()).isEqualTo(1);
        assertThat(outbox().getStatus()).isEqualTo(MQOutboxStatus.PUBLISHED);

        ConsumerRecord<String, String> record = pollOne();
        assertThat(consume(record, false)).isTrue();
        consumer.commitSync();
        consumer.seek(new TopicPartition(record.topic(), record.partition()), record.offset());
        ConsumerRecord<String, String> duplicate = pollOne();
        assertThat(consume(duplicate, false)).isFalse();

        assertThat(inboxCount()).isEqualTo(1L);
        assertThat(projectionCount()).isEqualTo(1L);
        assertThat(checkpoint()).isEqualTo(1L);
    }

    /**
     * RabbitMQ 真实重新入队后订单投影仍只提交一次。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @Test
    void rabbitOrderOutboxInboxAndProjectionCommitOnceAcrossRealRequeue() throws Exception {
        catalogService().place(command());
        MQOutboxDispatchResult dispatched = dispatch(rabbitSender(), NOW);
        assertThat(dispatched.published()).isEqualTo(1);
        assertThat(outbox().getStatus()).isEqualTo(MQOutboxStatus.PUBLISHED);

        try (Channel channel = rabbitConnection.createChannel()) {
            GetResponse first = pollRabbit(channel);
            assertThat(consumePayload(new String(first.getBody(), StandardCharsets.UTF_8), false)).isTrue();
            // 数据库已提交但 consumer ACK 丢失，真实 RabbitMQ 必须重新投递。
            channel.basicNack(first.getEnvelope().getDeliveryTag(), false, true);
            GetResponse duplicate = pollRabbit(channel);
            assertThat(duplicate.getEnvelope().isRedeliver()).isTrue();
            assertThat(consumePayload(new String(duplicate.getBody(), StandardCharsets.UTF_8), false)).isFalse();
            channel.basicAck(duplicate.getEnvelope().getDeliveryTag(), false);
        }

        assertThat(inboxCount()).isEqualTo(1L);
        assertThat(projectionCount()).isEqualTo(1L);
        assertThat(checkpoint()).isEqualTo(1L);
    }

    /**
     * RabbitMQ 消息无法路由时安排重试，路由恢复后可以投递。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @Test
    void rabbitUnroutableMessageReschedulesAndCanRecover() throws Exception {
        catalogService().place(command());
        MQOutboxDispatchResult failed = dispatch(unroutableRabbitSender(), NOW);
        assertThat(failed.rescheduled()).isEqualTo(1);
        assertThat(failed.published()).isZero();
        assertThat(outbox().getStatus()).isEqualTo(MQOutboxStatus.PENDING);

        MQOutboxDispatchResult recovered = dispatch(rabbitSender(), NOW.plusSeconds(5));
        assertThat(recovered.published()).isEqualTo(1);
        try (Channel channel = rabbitConnection.createChannel()) {
            GetResponse delivered = pollRabbit(channel);
            assertThat(consumePayload(new String(delivered.getBody(), StandardCharsets.UTF_8), false)).isTrue();
            channel.basicAck(delivered.getEnvelope().getDeliveryTag(), false);
        }
        assertThat(projectionCount()).isEqualTo(1L);
    }

    /**
     * Kafka 连接失败时安排重试，代理恢复后能够完成发布。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @Test
    void kafkaConnectionFailureReschedulesAndRealBrokerRecoveryPublishes() throws Exception {
        catalogService().place(command());
        try (KafkaProducer<String, String> unavailable = producer("127.0.0.1:1", true)) {
            MQOutboxDispatchResult failed = dispatch(kafkaSender(unavailable), NOW);
            assertThat(failed.rescheduled()).isEqualTo(1);
            assertThat(failed.published()).isZero();
        }
        assertThat(outbox().getStatus()).isEqualTo(MQOutboxStatus.PENDING);
        assertThat(outbox().getAttempts()).isEqualTo(1);

        MQOutboxDispatchResult recovered = dispatch(kafkaSender(producer), NOW.plusSeconds(5));
        assertThat(recovered.published()).isEqualTo(1);
        ConsumerRecord<String, String> record = pollOne();
        assertThat(consume(record, false)).isTrue();
        assertThat(projectionCount()).isEqualTo(1L);
    }

    /**
     * 消费失败后先回滚收件箱、投影和检查点再允许重试。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @Test
    void consumerFailureRollsBackInboxProjectionAndCheckpointBeforeRetry() throws Exception {
        catalogService().place(command());
        dispatch(kafkaSender(producer), NOW);
        ConsumerRecord<String, String> record = pollOne();

        assertThatThrownBy(() -> consume(record, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("projection failed");
        assertThat(inboxCount()).isZero();
        assertThat(projectionCount()).isZero();
        assertThat(checkpoint()).isEqualTo(-1L);

        assertThat(consume(record, false)).isTrue();
        assertThat(inboxCount()).isEqualTo(1L);
        assertThat(projectionCount()).isEqualTo(1L);
        assertThat(checkpoint()).isEqualTo(1L);
    }

    /**
     * MySQL 发件箱写入失败时回滚同一事务中的订单。
     */
    @Test
    void outboxDatabaseFailureRollsBackCommittedOrderInMySql() {
        transactionTemplate.executeWithoutResult(status -> sharedEntityManager()
                .createNativeQuery("drop table ddd4j_mq_outbox").executeUpdate());

        assertThatThrownBy(() -> catalogService().place(command())).isInstanceOf(RuntimeException.class);

        assertThat(orderCount()).isZero();
    }

    /**
     * Broker 已确认而存储确认失败时，另一发布者只能在租约过期后重投同一消息。
     */
    @Test
    void shouldRedeliverToKafkaAfterConfirmationIsLost() {
        catalogService().place(command());
        MQDeliveryPolicy policy = MQDeliveryPolicy.productionDefault();
        EntityManager failedConfirmationManager = entityManagerFactory.createEntityManager();
        try {
            MQOutboxDispatcher dispatcher = new MQOutboxDispatcher(
                    new JpaMQOutboxStore(failedConfirmationManager), record -> {
                kafkaSender(producer).send(record);
                failedConfirmationManager.close();
            }, policy);

            MQOutboxDispatchResult first = dispatcher.dispatch("confirmation-lost", 1, NOW);
            assertThat(first.claimed()).isEqualTo(1);
            assertThat(first.confirmationLost()).isEqualTo(1);
            assertThat(first.published()).isZero();
            assertThat(first.rescheduled()).isZero();
        } finally {
            if (failedConfirmationManager.isOpen()) {
                failedConfirmationManager.close();
            }
        }

        OutboxRecordEntity leased = outbox();
        assertThat(leased.getStatus()).isEqualTo(MQOutboxStatus.LEASED);
        assertThat(leased.getLeaseOwner()).isEqualTo("confirmation-lost");
        assertThat(leased.getAttempts()).isEqualTo(1);
        ConsumerRecord<String, String> firstDelivery = pollOne();
        assertThat(firstDelivery.key()).isEqualTo(leased.getMessageId());
        assertThat(dispatch(kafkaSender(producer), NOW.plusSeconds(1)).claimed()).isZero();

        Instant takeoverAt = NOW.plus(policy.leaseDuration()).plusSeconds(1);
        assertThat(dispatch(kafkaSender(producer), takeoverAt).published()).isEqualTo(1);
        OutboxRecordEntity published = outbox();
        assertThat(published.getStatus()).isEqualTo(MQOutboxStatus.PUBLISHED);
        assertThat(published.getLeaseOwner()).isEqualTo("order-it-worker");
        assertThat(published.getAttempts()).isEqualTo(2);
        ConsumerRecord<String, String> secondDelivery = pollOne();
        assertThat(secondDelivery.key()).isEqualTo(firstDelivery.key());
        assertThat(secondDelivery.value()).isEqualTo(firstDelivery.value());
    }

    /**
     * 关联及因果标识穿过事件写入、JPA 领取和 Kafka 的原生消息头。
     *
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    @Test
    void shouldPreserveCausalHeadersAcrossJdbcOutboxClaim() throws Exception {
        IntegrationEventEnvelope event = objectMapper.treeToValue(objectMapper.createObjectNode()
                        .put("eventId", "event-1")
                        .put("eventType", "catalog.trade-order-placed")
                        .put("schemaVersion", 1)
                        .put("aggregateType", "TradeOrder")
                        .put("aggregateId", orderNo)
                        .put("tenantId", TENANT)
                        .put("occurredAt", NOW.toString())
                        .put("correlationId", "workflow-1")
                        .put("causationId", "previous-event-1")
                        .set("payload", objectMapper.createObjectNode().put("orderNo", orderNo)),
                IntegrationEventEnvelope.class);
        new SpringIntegrationEventWriter(entityManagerFactory,
                new JpaTransactionManager(entityManagerFactory), objectMapper).append(event, topic, NOW);

        assertThat(dispatch(record -> {
            assertThat(record.headers()).containsEntry(MQDeliveryHeaders.CORRELATION_ID, "workflow-1")
                    .containsEntry(MQDeliveryHeaders.CAUSATION_ID, "previous-event-1");
            kafkaSender(producer).send(record);
        }, NOW).published()).isEqualTo(1);

        ConsumerRecord<String, String> delivered = pollOne();
        assertThat(delivered.key()).isEqualTo(event.eventId());
        assertThat(delivered.headers().lastHeader(MQDeliveryHeaders.CORRELATION_ID).value())
                .isEqualTo("workflow-1".getBytes(StandardCharsets.UTF_8));
        assertThat(delivered.headers().lastHeader(MQDeliveryHeaders.CAUSATION_ID).value())
                .isEqualTo("previous-event-1".getBytes(StandardCharsets.UTF_8));
        assertThat(objectMapper.readValue(delivered.value(), IntegrationEventEnvelope.class)).isEqualTo(event);
    }

    /**
     * 装配使用真实持久化组件的订单服务。
     *
     * @return 用于端到端下单的业务服务
     */
    private CatalogService catalogService() {
        return new CatalogService(realTransactions(), new DomainEventPublisher() {
            @Override
            public <ID extends EntityId> void publish(DomainEvent<ID> event) {
                // 端到端测试关注可靠集成事件，本地通知不影响断言。
            }
        }, CLOCK, new SpringIntegrationEventWriter(entityManagerFactory,
                new JpaTransactionManager(entityManagerFactory), objectMapper),
                new TradeOrderIntegrationEventMapper(), topic);
    }

    /**
     * 将交易会话接入真实数据库的事务边界。
     *
     * @return 负责订单与发件箱共同提交的事务适配器
     */
    private TradeSession.Transactions realTransactions() {
        return new TradeSession.Transactions() {
            @Override
            public <T> T execute(String tenant, Function<TradeSession, T> work) {
                return transactionTemplate.execute(status -> work.apply(session()));
            }
        };
    }

    /**
     * 绑定订单处理所需的仓储和事务资源。
     *
     * @return 当前订单业务会话
     */
    private TradeSession session() {
        GoodsSpuRepository goods = new GoodsSpuRepository() {
            @Override
            public GoodsSpu lockByCode(String spuCode) {
                throw new AssertionError("下单不应修改商品");
            }

            @Override
            public GoodsSpu replace(GoodsSpu model) {
                throw new AssertionError("下单不应更换规格");
            }

            @Override
            public void deleteGoods(GoodsSpu model) {
                throw new AssertionError("下单不应删除商品");
            }

            @Override
            public GoodsSpu findByCode(String code) {
                return null;
            }

            @Override
            public GoodsSkuOffer findOffer(long shopId, String skuCode) {
                return new GoodsSkuOffer(1L, "Lunch", "Weekday", 1250L);
            }

            @Override
            public Optional<GoodsSpu> findById(Long id) {
                return Optional.empty();
            }

            @Override
            public GoodsSpu save(GoodsSpu aggregate) {
                return aggregate;
            }
        };
        TradeOrderRepository orders = new TradeOrderRepository() {
            @Override
            public TradeOrder findByOrderNo(String value) {
                return null;
            }

            @Override
            public TradeOrder lockByOrderNo(String value) {
                return null;
            }

            @Override
            public Optional<TradeOrder> findById(Long id) {
                return Optional.empty();
            }

            @Override
            public TradeOrder save(TradeOrder aggregate) {
                sharedEntityManager().persist(new ReliableOrderRow(aggregate.getTenantId(),
                        aggregate.getOrderNo(), aggregate.getGrossAmountCent()));
                sharedEntityManager().flush();
                return aggregate;
            }
        };
        return new TradeSession() {
            @Override
            public GoodsSpuRepository goods() {
                return goods;
            }

            @Override
            public TradeOrderRepository orders() {
                return orders;
            }
        };
    }

    /**
     * 在指定时间触发一轮待发消息派发。
     *
     * @param sender 本轮测试使用的消息发送器
     * @param now    当前操作的时间基准
     * @return 领取、投递和重排行数的统计结果
     */
    private MQOutboxDispatchResult dispatch(MQOutboxSender sender, Instant now) {
        return new SpringOutboxDispatcher(entityManagerFactory, sender,
                MQDeliveryPolicy.productionDefault())
                .dispatch("order-it-worker", 10, now);
    }

    /**
     * 将 Kafka 的发送回调转换为投递确认。
     *
     * @param kafkaProducer 承担真实发送的 Kafka 生产者
     * @return 由生产者回调决定成功或失败的发送器
     */
    private MQOutboxSender kafkaSender(KafkaProducer<String, String> kafkaProducer) {
        return record -> {
            ProducerRecord<String, String> message = new ProducerRecord<>(record.destination(),
                    record.messageId(), record.payload());
            record.headers().forEach((name, value) -> message.headers().add(name,
                    value.getBytes(StandardCharsets.UTF_8)));
            try {
                kafkaProducer.send(message).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted waiting for Kafka ACK", exception);
            } catch (ExecutionException | TimeoutException exception) {
                throw new IllegalStateException("Kafka publish failed or ACK is unknown", exception);
            }
        };
    }

    /**
     * 将 RabbitMQ 发布确认转换为派发器的发送结果。
     *
     * @return 可接收代理确认的 RabbitMQ 发送器
     */
    private MQOutboxSender rabbitSender() {
        return record -> {
            try (Channel channel = rabbitConnection.createChannel()) {
                channel.queueDeclare(record.destination(), true, false, false, null);
                channel.confirmSelect();
                AtomicBoolean returned = new AtomicBoolean();
                channel.addReturnListener((com.rabbitmq.client.ReturnCallback) message -> returned.set(true));
                channel.basicPublish("", record.destination(), true, rabbitProperties(record),
                        record.payload().getBytes(StandardCharsets.UTF_8));
                channel.waitForConfirmsOrDie(5000L);
                if (returned.get()) {
                    throw new IllegalStateException("RabbitMQ returned an unroutable message");
                }
            } catch (Exception exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException("RabbitMQ publish failed or ACK is unknown", exception);
            }
        };
    }

    /**
     * 为路由失败场景创建无法投递到目标队列的发送器。
     *
     * @return 用于验证退回和重试的发送器
     */
    private MQOutboxSender unroutableRabbitSender() {
        return record -> {
            String exchange = record.destination() + "-unroutable";
            try (Channel channel = rabbitConnection.createChannel()) {
                channel.exchangeDeclare(exchange, "direct", false);
                channel.confirmSelect();
                AtomicBoolean returned = new AtomicBoolean();
                channel.addReturnListener((com.rabbitmq.client.ReturnCallback) message -> returned.set(true));
                channel.basicPublish(exchange, "missing-queue", true, rabbitProperties(record),
                        record.payload().getBytes(StandardCharsets.UTF_8));
                channel.waitForConfirmsOrDie(5000L);
                if (!returned.get()) {
                    throw new AssertionError("RabbitMQ did not return the unroutable test message");
                }
                throw new IllegalStateException("RabbitMQ message was returned as unroutable");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted waiting for RabbitMQ return", exception);
            } catch (java.io.IOException | TimeoutException exception) {
                throw new IllegalStateException("RabbitMQ unroutable probe failed", exception);
            }
        };
    }

    /**
     * 将发件箱消息的元数据转换为 AMQP 属性。
     *
     * @param record 待发布的订单发件箱消息
     * @return 随消息一同发布的属性
     */
    private AMQP.BasicProperties rabbitProperties(io.ddd4j.mq.delivery.MQOutboxRecord record) {
        return new AMQP.BasicProperties.Builder()
                .contentType("application/json")
                .deliveryMode(2)
                .messageId(record.messageId())
                .headers(new HashMap<>(record.headers()))
                .build();
    }

    /**
     * 在限定时间内从测试队列读取消息。
     *
     * @param channel 用于接收测试消息的 RabbitMQ 通道
     * @return 代理返回的消息及其投递信息
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    private GetResponse pollRabbit(Channel channel) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            GetResponse response = channel.basicGet(topic, false);
            if (Objects.nonNull(response)) {
                return response;
            }
            TimeUnit.MILLISECONDS.sleep(100);
        }
        throw new AssertionError("No RabbitMQ delivery received within 30 seconds");
    }

    /**
     * 从测试主题中读取一条已发布的订单消息。
     *
     * @return 待交给消费端的 Kafka 记录
     */
    private ConsumerRecord<String, String> pollOne() {
        if (Objects.isNull(consumer)) {
            Map<String, Object> properties = new HashMap<>();
            properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
            properties.put(ConsumerConfig.GROUP_ID_CONFIG, "order-it-" + UUID.randomUUID());
            properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
            properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
            properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            consumer = new KafkaConsumer<>(properties);
            consumer.subscribe(ImmutableList.of(topic));
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
            if (!records.isEmpty()) {
                return records.iterator().next();
            }
        }
        throw new AssertionError("No Kafka record received within 30 seconds");
    }

    /**
     * 读取 Kafka 记录并在消费事务内处理订单事件。
     *
     * @param record         从 Kafka 读取的订单消息
     * @param failProjection 是否在投影写入时注入失败
     * @return 本次消息是否首次进入业务处理
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    private Boolean consume(ConsumerRecord<String, String> record, boolean failProjection) throws Exception {
        return consumePayload(record.value(), failProjection);
    }

    /**
     * 解码订单消息并协调收件箱登记与投影提交。
     *
     * @param payload        代理收到的订单消息正文
     * @param failProjection 是否在投影写入时注入失败
     * @return 是否实际执行本次业务处理
     * @throws Exception 订单消息收发、解码或事务资源操作失败时
     */
    private Boolean consumePayload(String payload, boolean failProjection) throws Exception {
        IntegrationEventEnvelope envelope = objectMapper.readValue(payload, IntegrationEventEnvelope.class);
        return transactionTemplate.execute(status -> new MQInboxProcessor(
                new SpringMQInboxStore(entityManagerFactory), STREAM)
                .process(envelope.eventId(), NOW, () -> runner(envelope)
                        .runOnce(projectionView(failProjection))));
    }

    /**
     * 装配本次视图更新和检查点提交使用的投影运行器。
     *
     * @param envelope 驱动本次订单投影的集成事件
     * @return 可执行单批投影的运行器
     */
    private ProjectionRunner<IntegrationEventEnvelope> runner(IntegrationEventEnvelope envelope) {
        EntityManager entityManager = sharedEntityManager();
        ProjectionService projectionService = new DefaultProjectionService(
                new EntityManagerProjectionPositionRepository(entityManager));
        EventChunkReader<IntegrationEventEnvelope> reader = (streamId, from, limit, types) -> from == 0L
                ? new EventChunk<>(ImmutableList.of(envelope), 1L) : EventChunk.empty(from);
        return new ProjectionRunner<>(projectionService, reader, NoopProjectionMetrics.INSTANCE,
                new SpringProjectionCommitter(entityManagerFactory, new JpaTransactionManager(entityManagerFactory)));
    }

    /**
     * 创建可按需模拟写入失败的订单投影视图。
     *
     * @param failProjection 是否在投影写入时注入失败
     * @return 消费端更新的订单视图
     */
    private ProjectionView<IntegrationEventEnvelope> projectionView(boolean failProjection) {
        return new ProjectionView<IntegrationEventEnvelope>() {
            @Override
            public String getName() {
                return STREAM;
            }

            @Override
            public String getCron() {
                return "";
            }

            @Override
            public Collection<String> getEventTypes() {
                return ImmutableSet.of("catalog.trade-order-placed");
            }

            @Override
            public void handleEvents(Collection<IntegrationEventEnvelope> events) {
                for (IntegrationEventEnvelope event : events) {
                    sharedEntityManager().persist(new ReliableOrderProjectionRow(
                            event.payload().path("orderNo").asText(), event.tenantId(),
                            event.payload().path("grossAmountCent").asLong(), event.eventId()));
                    sharedEntityManager().flush();
                    if (failProjection) {
                        throw new IllegalStateException("projection failed");
                    }
                }
            }
        };
    }

    /**
     * 创建可触发订单和集成事件写入的下单命令。
     *
     * @return 本轮交易的下单参数
     */
    private PlaceTradeOrderCmd command() {
        PlaceTradeOrderCmd command = new PlaceTradeOrderCmd();
        command.setTenantId(TENANT);
        command.setOrderNo(orderNo);
        command.setShopId(7L);
        TradeOrderItemCmd item = new TradeOrderItemCmd();
        item.setSkuCode("S1");
        item.setQuantity(1L);
        command.setItems(ImmutableList.of(item));
        return command;
    }

    /**
     * 为发送成功或快速失败场景配置 Kafka 生产者。
     *
     * @param bootstrapServers 测试 Kafka 集群的引导地址
     * @param failFast         是否缩短失败等待以模拟代理不可用
     * @return 连接到指定代理的生产者
     */
    private KafkaProducer<String, String> producer(String bootstrapServers, boolean failFast) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        properties.put(ProducerConfig.RETRIES_CONFIG, 0);
        properties.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, failFast ? 500 : 5000);
        properties.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, failFast ? 500 : 5000);
        properties.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, failFast ? 1000 : 10000);
        return new KafkaProducer<>(properties);
    }

    /**
     * 回读订单事务登记的发件箱实体。
     *
     * @return 保存订单集成事件的消息行
     */
    private OutboxRecordEntity outbox() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        OutboxRecordEntity record = entityManager.createQuery(
                "select e from OutboxRecordEntity e", OutboxRecordEntity.class).getSingleResult();
        entityManager.close();
        return record;
    }

    /**
     * 核对业务订单的提交结果。
     *
     * @return 已持久化的订单数
     */
    private long orderCount() {
        return count("ReliableOrderRow");
    }

    /**
     * 核对消费端的视图写入结果。
     *
     * @return 已提交的订单投影数
     */
    private long projectionCount() {
        return count("ReliableOrderProjectionRow");
    }

    /**
     * 核对消费端的去重记录。
     *
     * @return 已提交的收件箱记录数
     */
    private long inboxCount() {
        return count("InboxRecordEntity");
    }

    /**
     * 查询消费投影下次读取的位置。
     *
     * @return 持久化的检查点值
     */
    private long checkpoint() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, STREAM);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }

    /**
     * 独立查询已持久化的记录总数。
     *
     * @param entityName 需要统计的持久化实体名称
     * @return 数据库中可见的记录数
     */
    private long count(String entityName) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        Long result = entityManager.createQuery("select count(e) from " + entityName + " e", Long.class)
                .getSingleResult();
        entityManager.close();
        return result;
    }

    /**
     * 获取跟随当前 Spring 事务的实体管理器。
     *
     * @return 绑定到当前事务上下文的共享代理
     */
    private EntityManager sharedEntityManager() {
        return SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
    }
}
