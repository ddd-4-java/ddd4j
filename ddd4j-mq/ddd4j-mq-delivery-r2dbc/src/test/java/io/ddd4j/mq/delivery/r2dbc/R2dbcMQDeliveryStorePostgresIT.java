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
package io.ddd4j.mq.delivery.r2dbc;

import java.util.Collections;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityIdPath;
import io.ddd4j.core.ddd.event.StringEntityId;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.PublishResult;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用真实 PostgreSQL 验证 R2DBC 可靠投递的事务与条件更新。
 */
@Testcontainers(disabledWithoutDocker = true)
class R2dbcMQDeliveryStorePostgresIT {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final MQDeliveryPolicy POLICY = new MQDeliveryPolicy(
            Duration.ofSeconds(30), 2, Duration.ofSeconds(1), Duration.ofSeconds(2), 0.0D);

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private ConnectionFactory connectionFactory;
    private R2dbcMQOutboxStore outbox;
    private R2dbcMQInboxStore inbox;

    @BeforeEach
    void setUp() {
        connectionFactory = new PostgresqlConnectionFactory(PostgresqlConnectionConfiguration.builder()
                .host(POSTGRES.getHost())
                .port(POSTGRES.getMappedPort(5432))
                .database(POSTGRES.getDatabaseName())
                .username(POSTGRES.getUsername())
                .password(POSTGRES.getPassword())
                .build());
        execute("drop table if exists ddd4j_mq_outbox").block();
        execute("drop table if exists ddd4j_mq_inbox").block();
        execute("create table ddd4j_mq_outbox ("
                + "message_id varchar(128) primary key, destination varchar(512) not null, "
                + "payload text not null, headers text, status varchar(16) not null, "
                + "available_at timestamptz not null, lease_owner varchar(128), lease_until timestamptz, "
                + "attempts int not null, last_error text, published_at timestamptz)").block();
        execute("create table ddd4j_mq_inbox (consumer_id varchar(128) not null, "
                + "message_id varchar(128) not null, processed_at timestamptz not null, "
                + "primary key (consumer_id, message_id))").block();
        outbox = new R2dbcMQOutboxStore(connectionFactory);
        inbox = new R2dbcMQInboxStore();
    }

    @Test
    void postgresWriterAndInboxRollbackWithCallerTransaction() {
        R2dbcIntegrationEventWriter writer = new R2dbcIntegrationEventWriter(outbox,
                JsonMapper.builder().findAndAddModules().build());
        Mono<PublishResult> rolledBack = Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.beginTransaction())
                                .then(writer.append(connection, envelope(), "orders", NOW))
                                .then(inbox.recordIfAbsent(connection, "consumer", "event-1", NOW))
                                .then(Mono.from(connection.rollbackTransaction()))
                                .thenReturn(PublishResult.STORED_FOR_RETRY),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close()));

        StepVerifier.create(rolledBack).expectNext(PublishResult.STORED_FOR_RETRY).verifyComplete();
        assertThat(count("ddd4j_mq_outbox")).isZero();
        assertThat(count("ddd4j_mq_inbox")).isZero();
    }

    @Test
    void postgresCompetingClaimHasOnlyOneOwner() {
        seed(record("event-1", NOW));
        Mono<List<MQOutboxRecord>> first = outbox.claim("worker-1", NOW, 10, POLICY).collectList();
        Mono<List<MQOutboxRecord>> second = outbox.claim("worker-2", NOW, 10, POLICY).collectList();

        StepVerifier.create(Mono.zip(first, second))
                .assertNext(claimed -> {
                    assertThat(claimed.getT1().size() + claimed.getT2().size()).isEqualTo(1);
                    List<MQOutboxRecord> winner = claimed.getT1().isEmpty() ? claimed.getT2() : claimed.getT1();
                    assertThat(winner.get(0).attempts()).isEqualTo(1);
                })
                .verifyComplete();
        StepVerifier.create(outbox.markPublished("event-1", "missing-owner", NOW.plusSeconds(1)))
                .expectNext(false).verifyComplete();
    }

    @Test
    void postgresExpiredLeaseAndDeadReplayRecover() {
        seed(record("event-1", NOW));
        StepVerifier.create(outbox.claim("worker-1", NOW, 1, POLICY)).expectNextCount(1).verifyComplete();
        StepVerifier.create(outbox.claim("worker-2", NOW.plusSeconds(31), 1, POLICY))
                .expectNextMatches(record -> "worker-2".equals(record.leaseOwner()) && record.attempts() == 2)
                .verifyComplete();

        MQDeliveryPolicy once = new MQDeliveryPolicy(
                Duration.ofSeconds(30), 1, Duration.ofSeconds(1), Duration.ofSeconds(2), 0.0D);
        StepVerifier.create(outbox.reschedule("event-1", "worker-2", NOW.plusSeconds(32), "failed", once))
                .expectNext(true).verifyComplete();
        assertThat(status("event-1")).isEqualTo(MQOutboxStatus.DEAD.name());
        StepVerifier.create(outbox.replay("event-1", NOW.plusSeconds(40))).expectNext(true).verifyComplete();
        StepVerifier.create(outbox.claim("worker-3", NOW.plusSeconds(41), 1, POLICY))
                .expectNextMatches(record -> "worker-3".equals(record.leaseOwner()) && record.attempts() == 1)
                .verifyComplete();
    }

    @Test
    void postgresInboxDeduplicatesPerConsumer() {
        StepVerifier.create(inTransaction(connection -> inbox.recordIfAbsent(connection, "consumer", "event-1", NOW)))
                .expectNext(true).verifyComplete();
        StepVerifier.create(inTransaction(connection -> inbox.recordIfAbsent(connection, "consumer", "event-1", NOW)))
                .expectNext(false).verifyComplete();
        StepVerifier.create(inTransaction(connection ->
                        inbox.recordIfAbsent(connection, "another-consumer", "event-1", NOW)))
                .expectNext(true).verifyComplete();
        assertThat(count("ddd4j_mq_inbox")).isEqualTo(2);
    }

    private void seed(MQOutboxRecord record) {
        Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.beginTransaction())
                                .then(outbox.append(connection, record))
                                .then(Mono.from(connection.commitTransaction())),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close())).block();
    }

    private <T> Mono<T> inTransaction(Function<Connection, Mono<T>> work) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.beginTransaction())
                                .then(Mono.defer(() -> work.apply(connection)))
                                .flatMap(result -> Mono.from(connection.commitTransaction()).thenReturn(result)),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close()));
    }

    private long count(String table) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement("select count(*) from " + table).execute())
                                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class)))),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close())).block();
    }

    private String status(String messageId) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement("select status from ddd4j_mq_outbox where message_id=$1")
                                .bind(0, messageId).execute())
                                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, String.class)))),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close())).block();
    }

    private Mono<Void> execute(String sql) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement(sql).execute())
                                .flatMap(result -> Mono.from(result.getRowsUpdated())).then(),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close()));
    }

    private MQOutboxRecord record(String messageId, Instant availableAt) {
        return MQOutboxRecord.pending(messageId, "orders", "{}", Collections.emptyMap(), availableAt);
    }

    private IntegrationEventEnvelope envelope() {
        DomainEvent<StringEntityId> event = new DomainEvent<StringEntityId>(
                new EntityIdPath(new StringEntityId("order-1"))) {
        };
        return IntegrationEventEnvelope.builder().fromDomainEvent(event)
                .eventType("order.created")
                .schemaVersion(1)
                .aggregateType("Order")
                .aggregateId("order-1")
                .aggregateVersion(1L)
                .tenantId("tenant-1")
                .payload(JsonNodeFactory.instance.objectNode().put("orderNo", "order-1"))
                .build();
    }
}
