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
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class R2dbcIntegrationEventRelayTest {

    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    /**
     * 作为领域事件来源的测试聚合标识。
     */
    private static final TestRoot ROOT = new TestRoot("order-1");

    /**
     * 仅在响应式发送确认后推进检查点。
     */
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

    /**
     * 确认失败时保留原事件，重启后从原检查点继续。
     */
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

    /**
     * 不匹配的事件无需发送也能推进检查点。
     */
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

    /**
     * 确认前取消订阅时保留原检查点。
     */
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

    /**
     * 组装事件读取、消息确认及检查点更新链路。
     *
     * @param events      供中继依次读取的事件
     * @param checkpoints 记录中继进度的检查点存储
     * @param sender      本轮测试使用的消息发送器
     * @param mapper      筛选和转换领域事件的映射器
     * @return 使用指定发送器的事件中继
     */
    private R2dbcIntegrationEventRelay relay(List<AsyncStoredEvent> events,
                                              RecordingCheckpointStore checkpoints,
                                              ReactiveIntegrationEventSender sender,
                                              IntegrationEventMapper<DomainEvent<?>> mapper) {
        return new R2dbcIntegrationEventRelay(new RecordingEventStore(events), mapper, sender,
                checkpoints, "orders", JsonMapper.builder().findAndAddModules().build());
    }

    /**
     * 创建接受测试事件的公开事件映射器。
     *
     * @return 供中继选择消息的映射器
     */
    private IntegrationEventMapper<DomainEvent<?>> matchingMapper() {
        return R2dbcIntegrationEventRelayTest::envelope;
    }

    /**
     * 为领域事件构造可对外传输的消息信封。
     *
     * @param event 当前用例交给处理器的事件
     * @return 包含事件标识和协议元数据的集成事件
     */
    private static IntegrationEventEnvelope envelope(DomainEvent<?> event) {
        return IntegrationEventEnvelope.builder().fromDomainEvent(event)
                .eventType("order.placed")
                .schemaVersion(1)
                .payload(JsonMapper.builder().build().createObjectNode().put("orderNo", "order-1"))
                .build();
    }

    /**
     * 按指定位置生成异步事件批次。
     *
     * @param positions 模拟事件在全局流中的位置
     * @return 供中继读取的有序事件列表
     */
    private List<AsyncStoredEvent> events(long... positions) {
        List<AsyncStoredEvent> events = new ArrayList<>();
        for (long position : positions) {
            TestEvent event = new TestEvent();
            events.add(new AsyncStoredEvent(event.getEventId(), "Order", ROOT, 1L, position,
                    event.getEventTimestamp(), event, null, null));
        }
        return events;
    }

    /**
     * 记录检查点推进请求，用于识别未确认时的错误推进。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class RecordingCheckpointStore implements ReactiveRelayCheckpointStore {
        /**
         * 当前保存的下一读取位置。
         */
        private final AtomicLong position = new AtomicLong();
        /**
         * 检查点每次保存的位置，用于核对确认顺序。
         */
        private final List<Long> saves = new ArrayList<>();

        /**
         * 读取中继恢复时应从何处继续。
         *
         * @return 下一个待处理的事件位置
         */
        @Override
        public Mono<Long> load() {
            return Mono.fromCallable(position::get);
        }

        /**
         * 记录中继完成确认后的下一个读取位置。
         *
         * @param nextPosition 下次从事件存储读取的起点
         * @return 检查点保存完成的信号
         */
        @Override
        public Mono<Void> save(long nextPosition) {
            return Mono.fromRunnable(() -> {
                saves.add(nextPosition);
                position.set(nextPosition);
            });
        }

        /**
         * 从存储回读已提交的处理位置。
         *
         * @return 本轮操作后实际保存的位置
         */
        private long position() {
            return position.get();
        }
    }

    /**
     * 记录响应式事件读取的起点和数量，并提供指定的测试事件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class RecordingEventStore implements AsyncEventStore {
        /**
         * 本次中继可读取的有序事件。
         */
        private final List<AsyncStoredEvent> events;
        /**
         * 中继每次读取传入的起始位置。
         */
        private final List<Long> requestedFrom = new ArrayList<>();

        /**
         * 以有序的事件列表模拟中继的读取来源。
         *
         * @param events 供中继依次读取的事件
         */
        private RecordingEventStore(List<AsyncStoredEvent> events) {
            this.events = events;
        }

        /**
         * 从指定的全局位置起读取一批事件。
         *
         * @param fromPosition 开始读取的全局位置
         * @param limit        本轮操作的记录数上限
         * @return 按位置排列的事件批次
         */
        @Override
        public Flux<AsyncStoredEvent> readAll(long fromPosition, int limit) {
            requestedFrom.add(fromPosition);
            return Flux.fromIterable(events.stream()
                    .filter(event -> event.position() >= fromPosition)
                    .limit(limit)
                    .collect(Collectors.toList()));
        }

        /**
         * 中继夹具只支持按全局位置读取，拒绝追加事件。
         *
         * @param aggregateType   事件流所属的聚合类型
         * @param aggregateId     事件流所属的聚合标识
         * @param events          按流内顺序追加的事件
         * @param expectedVersion 追加前期望的聚合版本
         * @return 报告不支持该操作的错误信号
         */
        @Override
        public Mono<Void> append(String aggregateType, AggregateRootId aggregateId,
                                 Flux<? extends DomainEvent<?>> events, long expectedVersion) {
            return Mono.error(new UnsupportedOperationException());
        }

        /**
         * 中继夹具只支持按全局位置读取，拒绝按聚合流读取。
         *
         * @param aggregateType 事件流所属的聚合类型
         * @param aggregateId   事件流所属的聚合标识
         * @return 报告不支持该操作的错误信号
         */
        @Override
        public Flux<AsyncStoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
            return Flux.error(new UnsupportedOperationException());
        }

        /**
         * 中继夹具只支持按全局位置读取，拒绝按聚合流读取。
         *
         * @param aggregateType 事件流所属的聚合类型
         * @param aggregateId   事件流所属的聚合标识
         * @param fromVersion   读取范围的起始版本
         * @param toVersion     读取范围的结束版本
         * @return 报告不支持该操作的错误信号
         */
        @Override
        public Flux<AsyncStoredEvent> read(String aggregateType, AggregateRootId aggregateId,
                                           long fromVersion, long toVersion) {
            return Flux.error(new UnsupportedOperationException());
        }
    }

    /**
     * 用于观察转发成功、失败和重投行为的领域事件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestEvent extends DomainEvent<TestRoot> {
        /**
         * 提供用于验证事件映射的测试实例。
         */
        private TestEvent() {
            super(new EntityIdPath(ROOT));
        }
    }

    /**
     * 响应式转发用例使用的聚合根标识。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestRoot implements AggregateRootId {
        /**
         * 组合类型化聚合标识所用的实体类型。
         */
        private static final EntityType TYPE = new StringEntityType("Order");
        /**
         * 用于标识往返转换的原始键值。
         */
        private final String value;

        /**
         * 保存事件中继测试使用的聚合标识。
         *
         * @param value 测试聚合的标识值
         */
        private TestRoot(String value) {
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
         * 比较两个标识的值。
         *
         * @param object 用于比较的对象
         * @return 标识值相同时为 {@code true}
         */
        @Override
        public boolean equals(Object object) {
            return object instanceof TestRoot && Objects.equals(value, ((TestRoot) object).value);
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
}
