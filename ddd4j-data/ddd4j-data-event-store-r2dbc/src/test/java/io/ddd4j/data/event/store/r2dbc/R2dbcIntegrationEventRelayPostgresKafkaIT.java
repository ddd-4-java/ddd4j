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
 */
@Testcontainers(disabledWithoutDocker = true)
class R2dbcIntegrationEventRelayPostgresKafkaIT {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.9.1"))
            .withTmpFs(ImmutableMap.of("/tmp/kafka-logs", "rw,size=512m,uid=1000,gid=1000",
                    "/opt/kafka/logs", "rw,size=128m,uid=1000,gid=1000"));

    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
    private PostgresqlConnectionFactory connectionFactory;
    private R2dbcAsyncEventStore eventStore;
    private ReactiveRelayCheckpointStore checkpointStore;
    private KafkaProducer<String, String> producer;
    private KafkaConsumer<String, String> consumer;
    private String topic;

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

    private R2dbcIntegrationEventRelay relay(ReactiveIntegrationEventSender sender) {
        IntegrationEventMapper<DomainEvent<?>> mapper = event -> IntegrationEventEnvelope.builder()
                .fromDomainEvent(event)
                .eventType("order.created")
                .schemaVersion(1)
                .payload(objectMapper.createObjectNode().put("orderNo", "order-relay"))
                .build();
        return new R2dbcIntegrationEventRelay(eventStore, mapper, sender, checkpointStore, topic, objectMapper);
    }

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

    private Mono<Void> execute(String sql) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement(sql).execute())
                                .flatMap(result -> Mono.from(result.getRowsUpdated())).then(),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close()));
    }

    private static final class PostgresCheckpointStore implements ReactiveRelayCheckpointStore {
        private final ConnectionFactory connectionFactory;

        private PostgresCheckpointStore(ConnectionFactory connectionFactory) {
            this.connectionFactory = connectionFactory;
        }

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

    private static final class TestAggregateRootId implements AggregateRootId {
        private static final EntityType TYPE = new StringEntityType("Order");
        private final String value;

        @JsonCreator
        private TestAggregateRootId(@JsonProperty("value") String value) {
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

        @JsonProperty("value")
        public String value() {
            return value;
        }

        @Override
        public boolean equals(Object object) {
            return object instanceof TestAggregateRootId && Objects.equals(value, ((TestAggregateRootId) object).value);
        }

        @Override
        public int hashCode() {
            return Objects.hash(value);
        }
    }

    static final class OrderCreatedEvent extends DomainEvent<TestAggregateRootId> {
        OrderCreatedEvent() {
            super();
        }

        OrderCreatedEvent(TestAggregateRootId id) {
            super(new EntityIdPath(id));
        }
    }
}
