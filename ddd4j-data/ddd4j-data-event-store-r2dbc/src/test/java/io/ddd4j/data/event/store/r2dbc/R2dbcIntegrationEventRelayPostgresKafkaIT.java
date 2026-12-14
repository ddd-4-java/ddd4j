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
package io.ddd4j.data.event.store.r2dbc;

import java.util.Collections;
import com.google.common.collect.ImmutableMap;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityIdPath;
import io.ddd4j.core.ddd.event.EntityIdRegistry;
import io.ddd4j.core.ddd.event.EntityType;
import io.ddd4j.core.ddd.event.StringEntityType;
import io.ddd4j.data.mq.store.r2dbc.relay.R2dbcIntegrationEventRelay;
import io.ddd4j.data.mq.store.r2dbc.relay.ReactiveIntegrationEventSender;
import io.ddd4j.data.mq.store.r2dbc.relay.ReactiveRelayCheckpointStore;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import io.r2dbc.spi.ConnectionFactory;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真实 R2DBC EventStore、PostgreSQL checkpoint 与 Kafka 响应式 ACK 的 Relay 验收。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class R2dbcIntegrationEventRelayPostgresKafkaIT {

    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    /**
     * 集成用例独享的 PostgreSQL 容器。
     */
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    /**
     * 用来验证真实发送确认和恢复行为的 Kafka 容器。
     */
    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.9.1"))
            .withTmpFs(ImmutableMap.of("/tmp/kafka-logs", "rw,size=512m,uid=1000,gid=1000",
                    "/opt/kafka/logs", "rw,size=128m,uid=1000,gid=1000"));

    /**
     * 用于验证集成事件 JSON 的映射器。
     */
    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
    /**
     * 用于区分业务事务与独立读写的响应式连接工厂。
     */
    private PostgresqlConnectionFactory connectionFactory;
    /**
     * 为消息中继提供订单事件的持久化存储。
     */
    private R2dbcAsyncEventStore eventStore;
    /**
     * 保存消息确认后读取位置的存储。
     */
    private ReactiveRelayCheckpointStore checkpointStore;
    /**
     * 负责向测试主题投递消息的 Kafka 生产者。
     */
    private KafkaProducer<String, String> producer;
    /**
     * 订阅测试主题以核对消息内容的 Kafka 消费者。
     */
    private KafkaConsumer<String, String> consumer;
    /**
     * 为本轮消息收发分配的独立主题。
     */
    private String topic;

    /**
     * 准备 PostgreSQL 事件流和隔离的 Kafka 主题。
     */
    @BeforeEach
    void setUp() {
        connectionFactory = new PostgresqlConnectionFactory(PostgresqlConnectionConfiguration.builder()
                .host(POSTGRES.getHost())
                .port(POSTGRES.getMappedPort(5432))
                .database(POSTGRES.getDatabaseName())
                .username(POSTGRES.getUsername())
                .password(POSTGRES.getPassword())
                .build());
        execute("drop table if exists ddd4j_event_store").block();
        execute("drop table if exists relay_checkpoint").block();
        execute("create table relay_checkpoint (id varchar(64) primary key, next_position bigint not null)").block();
        eventStore = new R2dbcAsyncEventStore(connectionFactory);
        checkpointStore = new PostgresCheckpointStore(connectionFactory);
        EntityIdRegistry.register("Order", TestAggregateRootId::new);
        topic = "relay-" + UUID.randomUUID();
        producer = producer(KAFKA.getBootstrapServers(), false);
    }

    /**
     * 释放中继用例持有的 Kafka 客户端。
     */
    @AfterEach
    void tearDown() {
        EntityIdRegistry.unregister("Order");
        if (Objects.nonNull(consumer)) {
            consumer.close();
        }
        if (Objects.nonNull(producer)) {
            producer.close();
        }
    }

    /**
     * Kafka 不可用时保留 PostgreSQL 检查点，恢复后按真实回调确认推进。
     */
    @Test
    void unavailableKafkaDoesNotAdvanceAndRealCallbackAckRecoversFromPostgresCheckpoint() {
        TestAggregateRootId id = new TestAggregateRootId("order-relay");
        OrderCreatedEvent first = new OrderCreatedEvent(id);
        OrderCreatedEvent second = new OrderCreatedEvent(id);
        StepVerifier.create(eventStore.append("Order", id, Flux.just(first, second), 0L)).verifyComplete();

        try (KafkaProducer<String, String> unavailable = producer("127.0.0.1:1", true)) {
            R2dbcIntegrationEventRelay broken = relay(kafkaSender(unavailable));
            StepVerifier.create(broken.relayOnce(10, NOW)).expectError().verify();
        }
        assertThat(checkpointStore.load().block()).isZero();

        R2dbcIntegrationEventRelay recovered = relay(kafkaSender(producer));
        StepVerifier.create(recovered.relayOnce(10, NOW)).expectNext(3L).verifyComplete();
        assertThat(checkpointStore.load().block()).isEqualTo(3L);

        List<ConsumerRecord<String, String>> delivered = pollMessages(2);
        assertThat(delivered).extracting(ConsumerRecord::key)
                .containsExactly(first.getEventId().asString(), second.getEventId().asString());
        assertThat(delivered).allSatisfy(record -> assertThat(record.value())
                .contains("order.created")
                .doesNotContain(OrderCreatedEvent.class.getName()));
    }

    /**
     * 组装事件读取、消息确认及检查点更新链路。
     *
     * @param sender 本轮测试使用的消息发送器
     * @return 使用指定发送器的事件中继
     */
    private R2dbcIntegrationEventRelay relay(ReactiveIntegrationEventSender sender) {
        IntegrationEventMapper<DomainEvent<?>> mapper = event -> IntegrationEventEnvelope.builder()
                .fromDomainEvent(event)
                .eventType("order.created")
                .schemaVersion(1)
                .payload(objectMapper.createObjectNode().put("orderNo", "order-relay"))
                .build();
        return new R2dbcIntegrationEventRelay(eventStore, mapper, sender, checkpointStore, topic, objectMapper);
    }

    /**
     * 将 Kafka 的发送回调转换为投递确认。
     *
     * @param kafkaProducer 承担真实发送的 Kafka 生产者
     * @return 由生产者回调决定成功或失败的发送器
     */
    private ReactiveIntegrationEventSender kafkaSender(KafkaProducer<String, String> kafkaProducer) {
        return record -> Mono.<Void>create(sink -> {
            ProducerRecord<String, String> message = new ProducerRecord<>(record.destination(),
                    record.messageId(), record.payload());
            record.headers().forEach((name, value) -> message.headers().add(name,
                    value.getBytes(StandardCharsets.UTF_8)));
            kafkaProducer.send(message, (metadata, exception) -> {
                if (Objects.nonNull(exception)) {
                    sink.error(exception);
                } else {
                    sink.success();
                }
            });
        });
    }

    /**
     * 从测试主题轮询消息直至满足预期或等待期结束。
     *
     * @param expected 预期的记录数量
     * @return 已收到的消息记录
     */
    private List<ConsumerRecord<String, String>> pollMessages(int expected) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "relay-it-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumer = new KafkaConsumer<>(properties);
        consumer.subscribe(Collections.singletonList(topic));
        List<ConsumerRecord<String, String>> received = new ArrayList<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (received.size() < expected && System.nanoTime() < deadline) {
            consumer.poll(Duration.ofMillis(500)).forEach(received::add);
        }
        assertThat(received).hasSize(expected);
        return received;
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
     * 执行准备数据或核对事务所需的 SQL。
     *
     * @param sql 要执行的参数化语句
     * @return 语句执行的完成或失败信号
     */
    private Mono<Void> execute(String sql) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement(sql).execute())
                                .flatMap(result -> Mono.from(result.getRowsUpdated())).then(),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close()));
    }

    /**
     * 在 PostgreSQL 保存转发进度，供 Kafka 确认失败与恢复用例重读。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class PostgresCheckpointStore implements ReactiveRelayCheckpointStore {
        /**
         * 用于区分业务事务与独立读写的响应式连接工厂。
         */
        private final ConnectionFactory connectionFactory;

        /**
         * 绑定中继确认后保存消费位置的 PostgreSQL 连接工厂。
         *
         * @param connectionFactory 为检查点操作提供连接的工厂
         */
        private PostgresCheckpointStore(ConnectionFactory connectionFactory) {
            this.connectionFactory = connectionFactory;
        }

        /**
         * 读取中继恢复时应从何处继续。
         *
         * @return 下一个待处理的事件位置
         */
        @Override
        public Mono<Long> load() {
            return Mono.usingWhen(connectionFactory.create(), connection ->
                            Mono.from(connection.createStatement(
                                            "select next_position from relay_checkpoint where id='orders'").execute())
                                    .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class))))
                                    .defaultIfEmpty(0L),
                    connection -> Mono.from(connection.close()),
                    (connection, error) -> Mono.from(connection.close()),
                    connection -> Mono.from(connection.close()));
        }

        /**
         * 记录中继完成确认后的下一个读取位置。
         *
         * @param nextPosition 下次从事件存储读取的起点
         * @return 检查点保存完成的信号
         */
        @Override
        public Mono<Void> save(long nextPosition) {
            return Mono.usingWhen(connectionFactory.create(), connection ->
                            Mono.from(connection.createStatement("insert into relay_checkpoint (id, next_position) "
                                            + "values ('orders', $1) on conflict(id) do update set "
                                            + "next_position=excluded.next_position")
                                    .bind(0, nextPosition)
                                    .execute())
                                    .flatMap(result -> Mono.from(result.getRowsUpdated())).then(),
                    connection -> Mono.from(connection.close()),
                    (connection, error) -> Mono.from(connection.close()),
                    connection -> Mono.from(connection.close()));
        }
    }

    /**
     * 供事件序列化和恢复使用的聚合标识。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestAggregateRootId implements AggregateRootId {
        /**
         * 组合类型化聚合标识所用的实体类型。
         */
        private static final EntityType TYPE = new StringEntityType("Order");
        /**
         * 用于标识往返转换的原始键值。
         */
        private final String value;

        /**
         * 保存可用于事件序列化的测试标识。
         *
         * @param value 测试聚合的标识值
         */
        @JsonCreator
        private TestAggregateRootId(@JsonProperty("value") String value) {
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

        /**
         * 读取测试聚合标识的原始值。
         *
         * @return 可用于 JSON 映射的标识值
         */
        @JsonProperty("value")
        public String value() {
            return value;
        }

        /**
         * 比较两个标识的值。
         *
         * @param object 用于比较的对象
         * @return 标识值相同时为 {@code true}
         */
        @Override
        public boolean equals(Object object) {
            return object instanceof TestAggregateRootId && Objects.equals(value, ((TestAggregateRootId) object).value);
        }

        /**
         * 根据标识值计算哈希码。
         *
         * @return 与标识相等规则一致的哈希值
         */
        @Override
        public int hashCode() {
            return Objects.hash(value);
        }
    }

    /**
     * 用于校验从事件表读取并转发到 Kafka 的订单创建事件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderCreatedEvent extends DomainEvent<TestAggregateRootId> {
        /**
         * 为事件反序列化提供无参构造入口。
         */
        OrderCreatedEvent() {
            super();
        }

        /**
         * 为事件流构造用于重放的订单创建事件。
         *
         * @param id 当前用例使用的记录标识
         */
        OrderCreatedEvent(TestAggregateRootId id) {
            super(new EntityIdPath(id));
        }
    }
}
