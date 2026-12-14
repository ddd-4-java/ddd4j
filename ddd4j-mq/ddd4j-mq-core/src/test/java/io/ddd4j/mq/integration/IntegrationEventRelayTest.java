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
package io.ddd4j.mq.integration;

import java.util.stream.Collectors;
import com.google.common.collect.ImmutableList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.ddd.event.*;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.delivery.MQInboxProcessor;
import io.ddd4j.mq.delivery.MQInboxStore;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxSender;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 事件流 可恢复集成事件 Relay 的单元契约。
 *
 * <p>用可验证的 fake 事件源、fake Broker 和 fake checkpoint 断言真实行为：
 * 按全局 position 续读、Broker ACK 后才保存 checkpoint、失败或未知 ACK 不推进、
 * 无匹配事件仍推进、崩溃恢复不跳过、重复投递由 messageId 与 Inbox 去重。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class IntegrationEventRelayTest {

    /**
     * 本批测试统一的当前时间。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    /**
     * Relay 发布的目标 Broker 地址。
     */
    private static final String DESTINATION = "integration.orders";
    /**
     * 应用侧映射出的稳定公开事件类型。
     */
    private static final String EVENT_TYPE = "order.placed";
    /**
     * 序列化集成事件信封的 JSON 映射器。
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();
    /**
     * 测试聚合根标识。
     */
    private static final TestAggregateRootId ROOT = new TestAggregateRootId("order-1");

    /**
     * 验证映射成功的事件按序发布，且 Broker ACK 之后 checkpoint 才推进到末位 position 加一。
     */
    @Test
    void mappedEventsArePublishedAndCheckpointAdvancesOnlyAfterAck() {
        List<StoredEvent> events = storedEvents(1L, 2L, 3L);
        RecordingEventStore source = new RecordingEventStore(events);
        RecordingBroker broker = new RecordingBroker();
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        IntegrationEventRelay relay = new IntegrationEventRelay(source, matchingMapper(), broker,
                checkpoints, DESTINATION, MAPPER);

        RelayBatchResult result = relay.relayOnce(10, NOW);

        assertThat(result.readCount()).isEqualTo(3);
        assertThat(result.publishedCount()).isEqualTo(3);
        assertThat(result.skippedCount()).isZero();
        assertThat(result.nextPosition()).isEqualTo(4L);
        assertThat(checkpoints.load()).isEqualTo(4L);
        assertThat(checkpoints.saves).isEqualTo(3);
        assertThat(broker.attempts).hasSize(3);
        assertThat(broker.delivered).hasSize(3);
        MQOutboxRecord first = broker.delivered.get(0);
        assertThat(first.messageId()).isEqualTo(events.get(0).eventId().asString());
        assertThat(first.destination()).isEqualTo(DESTINATION);
        assertThat(first.availableAt()).isEqualTo(NOW);
        assertThat(first.headers())
                .containsEntry(MQDeliveryHeaders.MESSAGE_ID, first.messageId())
                .containsEntry(IntegrationEventHeaders.EVENT_TYPE, EVENT_TYPE)
                .containsEntry(IntegrationEventHeaders.SCHEMA_VERSION, "1")
                .containsEntry(IntegrationEventHeaders.AGGREGATE_TYPE, "Order")
                .containsEntry(IntegrationEventHeaders.AGGREGATE_ID, "order-1")
                .containsEntry(IntegrationEventHeaders.AGGREGATE_VERSION, "1")
                .containsEntry(IntegrationEventHeaders.OCCURRED_AT,
                        events.get(0).payload().getEventTimestamp().toInstant().toString());
        assertThat(first.payload())
                .contains(EVENT_TYPE)
                .doesNotContain(TestDomainEvent.class.getName());
        assertThat(broker.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactlyElementsOf(events.stream().map(event -> event.eventId().asString()).collect(Collectors.toList()));
    }

    /**
     * 验证 mapper 不匹配的事件不发布，但仍按源 position 推进 checkpoint。
     */
    @Test
    void unmatchedEventsAdvanceCheckpointWithoutBrokerPublish() {
        List<StoredEvent> events = storedEvents(1L, 2L, 3L);
        EventId unmatched = events.get(1).eventId();
        RecordingEventStore source = new RecordingEventStore(events);
        RecordingBroker broker = new RecordingBroker();
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        IntegrationEventRelay relay = new IntegrationEventRelay(source, skippingMapper(unmatched), broker,
                checkpoints, DESTINATION, MAPPER);

        RelayBatchResult result = relay.relayOnce(10, NOW);

        assertThat(result.readCount()).isEqualTo(3);
        assertThat(result.publishedCount()).isEqualTo(2);
        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(result.nextPosition()).isEqualTo(4L);
        assertThat(checkpoints.load()).isEqualTo(4L);
        assertThat(broker.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactly(events.get(0).eventId().asString(), events.get(2).eventId().asString());
    }

    /**
     * 验证 Broker 发布失败或 ACK 结果未知时抛出，checkpoint 只停在最后已确认事件之后。
     */
    @Test
    void failedOrUnknownAckDoesNotAdvancePastFailedEvent() {
        List<StoredEvent> events = storedEvents(1L, 2L, 3L);
        RecordingEventStore source = new RecordingEventStore(events);
        RecordingBroker broker = new RecordingBroker();
        broker.failOnMessageId = events.get(1).eventId().asString();
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        IntegrationEventRelay relay = new IntegrationEventRelay(source, matchingMapper(), broker,
                checkpoints, DESTINATION, MAPPER);

        assertThatThrownBy(() -> relay.relayOnce(10, NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ack timeout");

        assertThat(checkpoints.load()).isEqualTo(2L);
        assertThat(broker.attempts).hasSize(2);
        assertThat(broker.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactly(events.get(0).eventId().asString());
    }

    /**
     * 验证失败后重启的 Relay 从 checkpoint 续读，既不重发已确认事件也不跳过未确认事件。
     */
    @Test
    void restartAfterFailureResumesFromCheckpointWithoutSkippingEvents() {
        List<StoredEvent> events = storedEvents(1L, 2L, 3L);
        RecordingEventStore source = new RecordingEventStore(events);
        RecordingBroker failing = new RecordingBroker();
        failing.failOnMessageId = events.get(1).eventId().asString();
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        IntegrationEventRelay broken = new IntegrationEventRelay(source, matchingMapper(), failing,
                checkpoints, DESTINATION, MAPPER);
        assertThatThrownBy(() -> broken.relayOnce(10, NOW)).isInstanceOf(IllegalStateException.class);

        RecordingBroker recovered = new RecordingBroker();
        IntegrationEventRelay resumed = new IntegrationEventRelay(source, matchingMapper(), recovered,
                checkpoints, DESTINATION, MAPPER);
        RelayBatchResult result = resumed.relayOnce(10, NOW);

        assertThat(source.requestedFrom).containsExactly(0L, 2L);
        assertThat(result.readCount()).isEqualTo(2);
        assertThat(result.publishedCount()).isEqualTo(2);
        assertThat(result.nextPosition()).isEqualTo(4L);
        assertThat(recovered.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactly(events.get(1).eventId().asString(), events.get(2).eventId().asString());
        assertThat(checkpoints.load()).isEqualTo(4L);
    }

    /**
     * 验证 ACK 后、checkpoint 保存前崩溃会以相同 messageId 重发，Inbox 只让业务处理一次。
     */
    @Test
    void crashBeforeCheckpointSaveRedeliversAndInboxDeduplicates() {
        List<StoredEvent> events = storedEvents(1L, 2L, 3L);
        RecordingEventStore source = new RecordingEventStore(events);
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        checkpoints.discardSaves = true;
        RecordingBroker firstRun = new RecordingBroker();
        IntegrationEventRelay crashed = new IntegrationEventRelay(source, matchingMapper(), firstRun,
                checkpoints, DESTINATION, MAPPER);
        crashed.relayOnce(10, NOW);
        assertThat(checkpoints.load()).isZero();

        checkpoints.discardSaves = false;
        RecordingBroker secondRun = new RecordingBroker();
        IntegrationEventRelay resumed = new IntegrationEventRelay(source, matchingMapper(), secondRun,
                checkpoints, DESTINATION, MAPPER);
        resumed.relayOnce(10, NOW);

        List<String> eventIds = events.stream().map(event -> event.eventId().asString()).collect(Collectors.toList());
        assertThat(firstRun.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactlyElementsOf(eventIds);
        assertThat(secondRun.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactlyElementsOf(eventIds);
        assertThat(checkpoints.load()).isEqualTo(4L);

        InMemoryInboxStore inbox = new InMemoryInboxStore();
        MQInboxProcessor processor = new MQInboxProcessor(inbox, "consumer-relay-test");
        AtomicInteger handled = new AtomicInteger();
        List<MQOutboxRecord> deliveries = new ArrayList<>(firstRun.delivered);
        deliveries.addAll(secondRun.delivered);
        for (MQOutboxRecord record : deliveries) {
            processor.process(record.messageId(), NOW, handled::incrementAndGet);
        }
        assertThat(handled.get()).isEqualTo(3);
    }

    /**
     * 验证没有新事件时空批次不写 checkpoint 也不触碰 Broker。
     */
    @Test
    void emptyBatchLeavesCheckpointAndBrokerUntouched() {
        RecordingEventStore source = new RecordingEventStore(storedEvents());
        RecordingBroker broker = new RecordingBroker();
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        IntegrationEventRelay relay = new IntegrationEventRelay(source, matchingMapper(), broker,
                checkpoints, DESTINATION, MAPPER);

        RelayBatchResult result = relay.relayOnce(10, NOW);

        assertThat(result.readCount()).isZero();
        assertThat(result.publishedCount()).isZero();
        assertThat(result.skippedCount()).isZero();
        assertThat(result.nextPosition()).isZero();
        assertThat(checkpoints.saves).isZero();
        assertThat(broker.attempts).isEmpty();
        assertThat(source.requestedFrom).containsExactly(0L);
    }

    /**
     * 验证 Relay 从持久化 checkpoint 位置开始读取，而不是从日志起点重扫。
     */
    @Test
    void relayStartsFromPersistedCheckpoint() {
        List<StoredEvent> events = storedEvents(1L, 2L, 3L);
        RecordingEventStore source = new RecordingEventStore(events);
        RecordingBroker broker = new RecordingBroker();
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore(3L);
        IntegrationEventRelay relay = new IntegrationEventRelay(source, matchingMapper(), broker,
                checkpoints, DESTINATION, MAPPER);

        RelayBatchResult result = relay.relayOnce(10, NOW);

        assertThat(source.requestedFrom).containsExactly(3L);
        assertThat(result.readCount()).isEqualTo(1);
        assertThat(broker.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactly(events.get(2).eventId().asString());
        assertThat(checkpoints.load()).isEqualTo(4L);
    }

    /**
     * 验证非法批大小在读取事件源之前被拒绝。
     */
    @Test
    void nonPositiveLimitIsRejectedBeforeReading() {
        RecordingEventStore source = new RecordingEventStore(storedEvents(1L));
        IntegrationEventRelay relay = new IntegrationEventRelay(source, matchingMapper(), new RecordingBroker(),
                new InMemoryCheckpointStore(), DESTINATION, MAPPER);

        assertThatThrownBy(() -> relay.relayOnce(0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(source.requestedFrom).isEmpty();
    }

    /**
     * 构造把所有领域事件都映射为集成事件的应侧 mapper。
     *
     * @return 稳定协议映射器
     */
    private static IntegrationEventMapper<DomainEvent<?>> matchingMapper() {
        return event -> IntegrationEventEnvelope.builder()
                .fromDomainEvent(event)
                .eventType(EVENT_TYPE)
                .schemaVersion(1)
                .payload(MAPPER.createObjectNode().put("orderNo", "A-" + event.getEventId().asString()))
                .build();
    }

    /**
     * 构造跳过指定领域事件的应侧 mapper，模拟无匹配集成事件。
     *
     * @param unmatched 不映射的事件标识
     * @return 返回 null 表示无匹配的映射器
     */
    private static IntegrationEventMapper<DomainEvent<?>> skippingMapper(EventId unmatched) {
        return event -> {
            if (Objects.equals(event.getEventId(), unmatched)) {
                return null;
            }
            return IntegrationEventEnvelope.builder()
                    .fromDomainEvent(event)
                    .eventType(EVENT_TYPE)
                    .schemaVersion(1)
                    .payload(MAPPER.createObjectNode().put("orderNo", "A-" + event.getEventId().asString()))
                    .build();
        };
    }

    /**
     * 按给定全局 position 构造升序持久化事件。
     *
     * @param positions 全局 position 列表
     * @return 按 position 升序的持久化事件
     */
    private static List<StoredEvent> storedEvents(long... positions) {
        return LongStream.of(positions).mapToObj(position -> {
            TestDomainEvent payload = new TestDomainEvent(ROOT);
            payload.setAggregateVersion(new AggregateVersion(position));
            return new StoredEvent(payload.getEventId(), "Order", ROOT, position, position,
                    ZonedDateTime.ofInstant(payload.getEventTimestamp().toInstant(), ZoneOffset.UTC),
                    payload, null, null);
        }).collect(Collectors.toList());
    }

    /**
     * 按 SPI 契约实现 readAll 包含语义并记录请求位点的内存事件源。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class RecordingEventStore implements EventStore {

        /**
         * 按 position 升序的持久化事件。
         */
        private final List<StoredEvent> events;
        /**
         * 每次 readAll 请求的起始 position。
         */
        private final List<Long> requestedFrom = new ArrayList<>();

        /**
         * 以有序的事件列表模拟中继的读取来源。
         *
         * @param events 供中继依次读取的事件
         */
        private RecordingEventStore(List<StoredEvent> events) {
            this.events = ImmutableList.copyOf(events);
        }

        /**
         * 中继夹具只支持按全局位置读取，拒绝追加事件。
         *
         * @param aggregateType   事件流所属的聚合类型
         * @param aggregateId     事件流所属的聚合标识
         * @param events          按流内顺序追加的事件
         * @param expectedVersion 追加前期望的聚合版本
         * @throws UnsupportedOperationException 此夹具仅支持全局读取
         */
        @Override
        public void append(String aggregateType, AggregateRootId aggregateId,
                           List<? extends DomainEvent<?>> events, long expectedVersion) {
            throw new UnsupportedOperationException();
        }

        /**
         * 中继夹具只支持按全局位置读取，拒绝按聚合流读取。
         *
         * @param aggregateType 事件流所属的聚合类型
         * @param aggregateId   事件流所属的聚合标识
         * @return 此操作始终抛出异常，不返回结果
         * @throws UnsupportedOperationException 此夹具仅支持全局读取
         */
        @Override
        public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
            throw new UnsupportedOperationException();
        }

        /**
         * 中继夹具只支持按全局位置读取，拒绝按聚合流读取。
         *
         * @param aggregateType 事件流所属的聚合类型
         * @param aggregateId   事件流所属的聚合标识
         * @param fromVersion   读取范围的起始版本
         * @param toVersion     读取范围的结束版本
         * @return 此操作始终抛出异常，不返回结果
         * @throws UnsupportedOperationException 此夹具仅支持全局读取
         */
        @Override
        public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId,
                                      long fromVersion, long toVersion) {
            throw new UnsupportedOperationException();
        }

        /**
         * 从指定的全局位置起读取一批事件。
         *
         * @param fromPosition 开始读取的全局位置
         * @param limit        本轮操作的记录数上限
         * @return 按位置排列的事件批次
         */
        @Override
        public List<StoredEvent> readAll(long fromPosition, int limit) {
            requestedFrom.add(fromPosition);
            return events.stream()
                    .filter(event -> event.position() >= fromPosition)
                    .limit(limit)
                    .collect(Collectors.toList());
        }
    }

    /**
     * 记录投递尝试并可按 messageId 模拟失败或未知 ACK 的 fake Broker。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class RecordingBroker implements MQOutboxSender {

        /**
         * 全部发送尝试，含失败尝试。
         */
        private final List<MQOutboxRecord> attempts = new ArrayList<>();
        /**
         * 收到 ACK 的消息。
         */
        private final List<MQOutboxRecord> delivered = new ArrayList<>();
        /**
         * 非空时该 messageId 的发送抛出超时异常，模拟失败或未知 ACK。
         */
        private String failOnMessageId;

        /**
         * 记录代理收到的投递尝试并按消息标识模拟发送失败。
         *
         * @param record 待写入或投递的消息
         */
        @Override
        public void send(MQOutboxRecord record) {
            attempts.add(record);
            if (Objects.nonNull(failOnMessageId) && failOnMessageId.equals(record.messageId())) {
                throw new IllegalStateException("broker ack timeout for " + record.messageId());
            }
            delivered.add(record);
        }
    }

    /**
     * 内存 checkpoint 存储，可丢弃保存以模拟 ACK 后、保存前崩溃。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class InMemoryCheckpointStore implements RelayCheckpointStore {

        /**
         * 下一个待读 position。
         */
        private long position;
        /**
         * 实际生效的保存次数。
         */
        private int saves;
        /**
         * 为真时保存被丢弃，模拟 checkpoint 落盘前进程崩溃。
         */
        private boolean discardSaves;

        /**
         * 初始化用于观察消息确认顺序的内存检查点。
         */
        private InMemoryCheckpointStore() {
            this(0L);
        }

        /**
         * 初始化用于观察消息确认顺序的内存检查点。
         *
         * @param position 本次测试保存的业务或消费位置
         */
        private InMemoryCheckpointStore(long position) {
            this.position = position;
        }

        /**
         * 读取中继恢复时应从何处继续。
         *
         * @return 下一个待处理的事件位置
         */
        @Override
        public long load() {
            return position;
        }

        /**
         * 按故障开关保留或丢弃检查点写入，模拟确认后进度未持久化。
         *
         * @param nextPosition 下次从事件存储读取的起点
         */
        @Override
        public void save(long nextPosition) {
            if (discardSaves) {
                return;
            }
            this.position = nextPosition;
            this.saves++;
        }
    }

    /**
     * 以 consumerId 与 messageId 组合键去重的内存 Inbox 存储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class InMemoryInboxStore implements MQInboxStore {

        /**
         * 已处理消息键集合。
         */
        private final Set<String> processed = ConcurrentHashMap.newKeySet();

        /**
         * 按消费者与消息标识登记首次处理。
         *
         * @param consumerId  独立去重的消费者标识
         * @param messageId   全局消息标识
         * @param processedAt 消费端登记处理完成的时间
         * @return 首次登记成功时为 {@code true}，重复消息返回 {@code false}
         */
        @Override
        public boolean recordIfAbsent(String consumerId, String messageId, Instant processedAt) {
            return processed.add(consumerId + "|" + messageId);
        }
    }

    /**
     * 测试用聚合标识。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestAggregateRootId implements AggregateRootId {

        /**
         * Java 序列化使用的版本标识。
         */
        private static final long serialVersionUID = 0L;
        /**
         * 测试聚合的实体类型。
         */
        private static final EntityType TYPE = new StringEntityType("Order");
        /**
         * 标识原值。
         */
        private final String value;

        /**
         * 保存可用于事件序列化的测试标识。
         *
         * @param value 测试聚合的标识值
         */
        private TestAggregateRootId(String value) {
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
     * 测试专用领域事件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestDomainEvent extends DomainEvent<TestAggregateRootId> {

        /**
         * 将测试事件关联到来源聚合。
         *
         * @param root 事件的来源聚合标识
         */
        private TestDomainEvent(TestAggregateRootId root) {
            super(new EntityIdPath(root));
        }
    }
}
