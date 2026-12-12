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
package io.ddd4j.sample.order.app.integration;

import io.ddd4j.data.mq.store.jpa.JpaMQOutboxStore;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import java.util.Collections;
import com.google.common.collect.ImmutableMap;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;
import io.ddd4j.core.cqrs.readmodel.DefaultProjectionService;
import io.ddd4j.core.cqrs.readmodel.EventChunk;
import io.ddd4j.core.cqrs.readmodel.EventChunkReader;
import io.ddd4j.core.cqrs.readmodel.NoopProjectionMetrics;
import io.ddd4j.core.cqrs.readmodel.ProjectionRunner;
import io.ddd4j.core.cqrs.readmodel.ProjectionService;
import io.ddd4j.core.cqrs.readmodel.ProjectionView;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.ddd.event.EntityId;
import io.ddd4j.data.projection.jpa.EntityManagerProjectionPositionRepository;
import io.ddd4j.data.projection.jpa.ProjectionPositionEntity;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQInboxProcessor;
import io.ddd4j.mq.delivery.MQOutboxDispatchResult;
import io.ddd4j.mq.delivery.MQOutboxDispatcher;
import io.ddd4j.mq.delivery.MQOutboxSender;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.sample.order.app.CatalogService;
import io.ddd4j.sample.order.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.order.client.command.TradeOrderItemCmd;
import io.ddd4j.sample.order.domain.gateway.GoodsSpuRepository;
import io.ddd4j.sample.order.domain.gateway.TradeOrderRepository;
import io.ddd4j.sample.order.domain.gateway.TradeSession;
import io.ddd4j.sample.order.domain.model.GoodsSkuOffer;
import io.ddd4j.sample.order.domain.model.GoodsSpu;
import io.ddd4j.sample.order.domain.model.TradeOrder;
import io.ddd4j.spring.delivery.SpringIntegrationEventWriter;
import io.ddd4j.spring.delivery.SpringMQInboxStore;
import io.ddd4j.spring.delivery.SpringOutboxDispatcher;
import io.ddd4j.spring.projection.SpringProjectionCommitter;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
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

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 真实 CatalogService、MySQL、Kafka、Outbox/Inbox 和条件投影的端到端验收。
 */
@Testcontainers(disabledWithoutDocker = true)
class ReliableOrderEndToEndTest {

    private static final String TENANT = "tenant-a";
    private static final String STREAM = "reliable-order-projection";
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("ddd4j_reliable_order");

    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.9.1"))
            .withTmpFs(ImmutableMap.of("/tmp/kafka-logs", "rw,size=512m,uid=1000,gid=1000",
                    "/opt/kafka/logs", "rw,size=128m,uid=1000,gid=1000"));

    @Container
    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1.8-management");

    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
    private EntityManagerFactory entityManagerFactory;
    private TransactionTemplate transactionTemplate;
    private KafkaProducer<String, String> producer;
    private KafkaConsumer<String, String> consumer;
    private Connection rabbitConnection;
    private String topic;
    private String orderNo;

    @BeforeEach
    void setUp() throws Exception {
        topic = "orders-" + UUID.randomUUID();
        orderNo = "O-" + UUID.randomUUID();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(),
                MYSQL.getUsername(), MYSQL.getPassword());
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("io.ddd4j.data.mq.store.jpa", "io.ddd4j.data.projection.jpa",
                "io.ddd4j.sample.order.app.integration");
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

    @Test
    void outboxDatabaseFailureRollsBackCommittedOrderInMySql() {
        transactionTemplate.executeWithoutResult(status -> sharedEntityManager()
                .createNativeQuery("drop table ddd4j_mq_outbox").executeUpdate());

        assertThatThrownBy(() -> catalogService().place(command())).isInstanceOf(RuntimeException.class);

        assertThat(orderCount()).isZero();
    }

    /** Broker 已确认而存储确认失败时，另一发布者只能在租约过期后重投同一消息。 */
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

    /** 关联及因果标识穿过事件写入、JPA 领取和 Kafka 的原生消息头。 */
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

    private TradeSession.Transactions realTransactions() {
        return new TradeSession.Transactions() {
            @Override
            public <T> T execute(String tenant, Function<TradeSession, T> work) {
                return transactionTemplate.execute(status -> work.apply(session()));
            }
        };
    }

    private TradeSession session() {
        GoodsSpuRepository goods = new GoodsSpuRepository() {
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

    private MQOutboxDispatchResult dispatch(MQOutboxSender sender, Instant now) {
        return new SpringOutboxDispatcher(entityManagerFactory, sender,
                MQDeliveryPolicy.productionDefault())
                .dispatch("order-it-worker", 10, now);
    }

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

    private AMQP.BasicProperties rabbitProperties(io.ddd4j.mq.delivery.MQOutboxRecord record) {
        return new AMQP.BasicProperties.Builder()
                .contentType("application/json")
                .deliveryMode(2)
                .messageId(record.messageId())
                .headers(new HashMap<>(record.headers()))
                .build();
    }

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
            consumer.subscribe(Collections.singletonList(topic));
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

    private Boolean consume(ConsumerRecord<String, String> record, boolean failProjection) throws Exception {
        return consumePayload(record.value(), failProjection);
    }

    private Boolean consumePayload(String payload, boolean failProjection) throws Exception {
        IntegrationEventEnvelope envelope = objectMapper.readValue(payload, IntegrationEventEnvelope.class);
        return transactionTemplate.execute(status -> new MQInboxProcessor(
                new SpringMQInboxStore(entityManagerFactory), STREAM)
                .process(envelope.eventId(), NOW, () -> runner(envelope)
                        .runOnce(projectionView(failProjection))));
    }

    private ProjectionRunner<IntegrationEventEnvelope> runner(IntegrationEventEnvelope envelope) {
        EntityManager entityManager = sharedEntityManager();
        ProjectionService projectionService = new DefaultProjectionService(
                new EntityManagerProjectionPositionRepository(entityManager));
        EventChunkReader<IntegrationEventEnvelope> reader = (streamId, from, limit, types) -> from == 0L
                ? new EventChunk<>(Collections.singletonList(envelope), 1L) : EventChunk.empty(from);
        return new ProjectionRunner<>(projectionService, reader, NoopProjectionMetrics.INSTANCE,
                new SpringProjectionCommitter(entityManagerFactory, new JpaTransactionManager(entityManagerFactory)));
    }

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
                return Collections.singleton("catalog.trade-order-placed");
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

    private PlaceTradeOrderCmd command() {
        PlaceTradeOrderCmd command = new PlaceTradeOrderCmd();
        command.setTenantId(TENANT);
        command.setOrderNo(orderNo);
        command.setShopId(7L);
        TradeOrderItemCmd item = new TradeOrderItemCmd();
        item.setSkuCode("S1");
        item.setQuantity(1L);
        command.setItems(Collections.singletonList(item));
        return command;
    }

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

    private OutboxRecordEntity outbox() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        OutboxRecordEntity record = entityManager.createQuery(
                "select e from OutboxRecordEntity e", OutboxRecordEntity.class).getSingleResult();
        entityManager.close();
        return record;
    }

    private long orderCount() {
        return count("ReliableOrderRow");
    }

    private long projectionCount() {
        return count("ReliableOrderProjectionRow");
    }

    private long inboxCount() {
        return count("InboxRecordEntity");
    }

    private long checkpoint() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, STREAM);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }

    private long count(String entityName) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        Long result = entityManager.createQuery("select count(e) from " + entityName + " e", Long.class)
                .getSingleResult();
        entityManager.close();
        return result;
    }

    private EntityManager sharedEntityManager() {
        return SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
    }
}
