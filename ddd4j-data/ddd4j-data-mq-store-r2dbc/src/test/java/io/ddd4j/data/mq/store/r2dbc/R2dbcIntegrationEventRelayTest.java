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
package io.ddd4j.data.mq.store.r2dbc;

import io.ddd4j.data.mq.store.r2dbc.relay.ReactiveRelayCheckpointStore;
import io.ddd4j.data.mq.store.r2dbc.relay.ReactiveIntegrationEventSender;
import io.ddd4j.data.mq.store.r2dbc.relay.R2dbcIntegrationEventRelay;
import java.util.stream.Collectors;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.AsyncEventStore;
import io.ddd4j.core.cqrs.eventstore.AsyncStoredEvent;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityIdPath;
import io.ddd4j.core.ddd.event.EntityType;
import io.ddd4j.core.ddd.event.StringEntityType;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 响应式 Relay 的 ACK、恢复、过滤和取消契约测试。
 */
class R2dbcIntegrationEventRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final TestRoot ROOT = new TestRoot("order-1");

    @Test
    void checkpointAdvancesOnlyAfterReactiveAck() {
        List<AsyncStoredEvent> events = events(1L, 2L);
        RecordingCheckpointStore checkpoints = new RecordingCheckpointStore();
        List<MQOutboxRecord> delivered = new ArrayList<>();
        ReactiveIntegrationEventSender sender = record -> Mono.fromRunnable(() -> {
            assertThat(checkpoints.saves).hasSize(delivered.size());
            delivered.add(record);
        });
        R2dbcIntegrationEventRelay relay = relay(events, checkpoints, sender, matchingMapper());

        StepVerifier.create(relay.relayOnce(10, NOW)).expectNext(3L).verifyComplete();

        assertThat(delivered).hasSize(2);
        assertThat(checkpoints.saves).containsExactly(2L, 3L);
    }

    @Test
    void failedAckDoesNotSkipEventAndRestartResumesCheckpoint() {
        List<AsyncStoredEvent> events = events(1L, 2L, 3L);
        RecordingEventStore source = new RecordingEventStore(events);
        RecordingCheckpointStore checkpoints = new RecordingCheckpointStore();
        String failedId = events.get(1).eventId().asString();
        ReactiveIntegrationEventSender failing = record -> record.messageId().equals(failedId)
                ? Mono.error(new IllegalStateException("ack timeout")) : Mono.empty();
        R2dbcIntegrationEventRelay broken = new R2dbcIntegrationEventRelay(source, matchingMapper(), failing,
                checkpoints, "orders", JsonMapper.builder().findAndAddModules().build());

        StepVerifier.create(broken.relayOnce(10, NOW))
                .expectErrorMatches(error -> "ack timeout".equals(error.getMessage()))
                .verify();
        assertThat(checkpoints.position()).isEqualTo(2L);

        R2dbcIntegrationEventRelay resumed = new R2dbcIntegrationEventRelay(source, matchingMapper(),
                record -> Mono.empty(), checkpoints, "orders",
                JsonMapper.builder().findAndAddModules().build());
        StepVerifier.create(resumed.relayOnce(10, NOW)).expectNext(4L).verifyComplete();
        assertThat(source.requestedFrom).containsExactly(0L, 2L);
    }

    @Test
    void unmatchedEventAdvancesWithoutSending() {
        List<AsyncStoredEvent> events = events(1L, 2L);
        RecordingCheckpointStore checkpoints = new RecordingCheckpointStore();
        List<MQOutboxRecord> delivered = new ArrayList<>();
        String skipped = events.get(0).eventId().asString();
        IntegrationEventMapper<DomainEvent<?>> mapper = event -> event.getEventId().asString().equals(skipped)
                ? null : envelope(event);
        R2dbcIntegrationEventRelay relay = relay(events, checkpoints, record -> {
            delivered.add(record);
            return Mono.empty();
        }, mapper);

        StepVerifier.create(relay.relayOnce(10, NOW)).expectNext(3L).verifyComplete();

        assertThat(delivered).hasSize(1);
        assertThat(delivered.get(0).messageId()).isEqualTo(events.get(1).eventId().asString());
        assertThat(checkpoints.position()).isEqualTo(3L);
    }

    @Test
    void cancellationBeforeAckNeverAdvancesCheckpoint() {
        RecordingCheckpointStore checkpoints = new RecordingCheckpointStore();
        R2dbcIntegrationEventRelay relay = relay(events(1L), checkpoints, record -> Mono.never(), matchingMapper());

        StepVerifier.create(relay.relayOnce(10, NOW))
                .thenAwait(Duration.ofMillis(10))
                .thenCancel()
                .verify();

        assertThat(checkpoints.saves).isEmpty();
    }

    private R2dbcIntegrationEventRelay relay(List<AsyncStoredEvent> events,
                                              RecordingCheckpointStore checkpoints,
                                              ReactiveIntegrationEventSender sender,
                                              IntegrationEventMapper<DomainEvent<?>> mapper) {
        return new R2dbcIntegrationEventRelay(new RecordingEventStore(events), mapper, sender,
                checkpoints, "orders", JsonMapper.builder().findAndAddModules().build());
    }

    private IntegrationEventMapper<DomainEvent<?>> matchingMapper() {
        return R2dbcIntegrationEventRelayTest::envelope;
    }

    private static IntegrationEventEnvelope envelope(DomainEvent<?> event) {
        return IntegrationEventEnvelope.builder().fromDomainEvent(event)
                .eventType("order.placed")
                .schemaVersion(1)
                .payload(JsonMapper.builder().build().createObjectNode().put("orderNo", "order-1"))
                .build();
    }

    private List<AsyncStoredEvent> events(long... positions) {
        List<AsyncStoredEvent> events = new ArrayList<>();
        for (long position : positions) {
            TestEvent event = new TestEvent();
            events.add(new AsyncStoredEvent(event.getEventId(), "Order", ROOT, 1L, position,
                    event.getEventTimestamp(), event, null, null));
        }
        return events;
    }

    private static final class RecordingCheckpointStore implements ReactiveRelayCheckpointStore {
        private final AtomicLong position = new AtomicLong();
        private final List<Long> saves = new ArrayList<>();

        @Override
        public Mono<Long> load() {
            return Mono.fromCallable(position::get);
        }

        @Override
        public Mono<Void> save(long nextPosition) {
            return Mono.fromRunnable(() -> {
                saves.add(nextPosition);
                position.set(nextPosition);
            });
        }

        private long position() {
            return position.get();
        }
    }

    private static final class RecordingEventStore implements AsyncEventStore {
        private final List<AsyncStoredEvent> events;
        private final List<Long> requestedFrom = new ArrayList<>();

        private RecordingEventStore(List<AsyncStoredEvent> events) {
            this.events = events;
        }

        @Override
        public Flux<AsyncStoredEvent> readAll(long fromPosition, int limit) {
            requestedFrom.add(fromPosition);
            return Flux.fromIterable(events.stream()
                    .filter(event -> event.position() >= fromPosition)
                    .limit(limit)
                    .collect(Collectors.toList()));
        }

        @Override
        public Mono<Void> append(String aggregateType, AggregateRootId aggregateId,
                                 Flux<? extends DomainEvent<?>> events, long expectedVersion) {
            return Mono.error(new UnsupportedOperationException());
        }

        @Override
        public Flux<AsyncStoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
            return Flux.error(new UnsupportedOperationException());
        }

        @Override
        public Flux<AsyncStoredEvent> read(String aggregateType, AggregateRootId aggregateId,
                                           long fromVersion, long toVersion) {
            return Flux.error(new UnsupportedOperationException());
        }
    }

    private static final class TestEvent extends DomainEvent<TestRoot> {
        private TestEvent() {
            super(new EntityIdPath(ROOT));
        }
    }

    private static final class TestRoot implements AggregateRootId {
        private static final EntityType TYPE = new StringEntityType("Order");
        private final String value;

        private TestRoot(String value) {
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

        @Override
        public boolean equals(Object object) {
            return object instanceof TestRoot && Objects.equals(value, ((TestRoot) object).value);
        }

        @Override
        public int hashCode() {
            return Objects.hash(value);
        }
    }
}
