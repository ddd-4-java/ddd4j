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
package io.ddd4j.data.event.store.mybatis;

import com.google.common.collect.ImmutableList;
import io.ddd4j.mq.integration.IntegrationEventRelay;
import io.ddd4j.mq.integration.RelayCheckpointStore;
import io.ddd4j.mq.integration.RelayBatchResult;

import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxSender;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 在 H2 事件流上验证 ACK 后推进与失败恢复。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class IntegrationEventRelayIT {
    /**
     * 事件流中用于筛选订单聚合的类型标识。
     */
    private static final String ORDER_TYPE = "Order";
    /**
     * Relay 发布的目标 Broker 地址。
     */
    private static final String DESTINATION = "integration.orders";
    /**
     * 应用侧映射出的稳定公开事件类型。
     */
    private static final String EVENT_TYPE = "order.placed";
    /**
     * 本批测试统一的当前时间。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    /**
     * 序列化集成事件信封的 JSON 映射器。
     */
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
            JsonMapper.builder().findAndAddModules().build();
    /**
     * 消息代理恢复后中继从 SQL 事件存储继续追赶。
     */
    @Test
    void relayRecoversAfterBrokerFailureAndCatchesUpOnSqlEventStore() {
        MybatisEventStore store = newStore();
        MybatisEventStoreTest.TestAggregateRootId id = new MybatisEventStoreTest.TestAggregateRootId("order-relay-recover");
        store.append(ORDER_TYPE, id, ImmutableList.of(new MybatisEventStoreTest.OrderCreatedEvent(id),
                new MybatisEventStoreTest.OrderCreatedEvent(id), new MybatisEventStoreTest.OrderCreatedEvent(id)), 0);
        List<StoredEvent> stored = store.read(ORDER_TYPE, id);
        assertThat(stored).hasSize(3);
        String firstId = stored.get(0).eventId().asString();
        String secondId = stored.get(1).eventId().asString();
        String thirdId = stored.get(2).eventId().asString();
        long lastPosition = stored.get(2).position();

        RecordingBroker failing = new RecordingBroker();
        failing.failOnMessageId = secondId;
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        IntegrationEventRelay broken = new IntegrationEventRelay(store, matchingMapper(), failing,
                checkpoints, DESTINATION, MAPPER);
        assertThatThrownBy(() -> broken.relayOnce(10, NOW)).isInstanceOf(IllegalStateException.class);
        assertThat(checkpoints.load()).isEqualTo(stored.get(0).position() + 1L);
        assertThat(failing.delivered).extracting(MQOutboxRecord::messageId).containsExactly(firstId);

        RecordingBroker recovered = new RecordingBroker();
        IntegrationEventRelay resumed = new IntegrationEventRelay(store, matchingMapper(), recovered,
                checkpoints, DESTINATION, MAPPER);
        RelayBatchResult resumedResult = resumed.relayOnce(10, NOW);
        assertThat(resumedResult.readCount()).isEqualTo(2);
        assertThat(recovered.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactly(secondId, thirdId);
        assertThat(checkpoints.load()).isEqualTo(lastPosition + 1L);

        RecordingBroker idle = new RecordingBroker();
        RelayBatchResult caughtUp = new IntegrationEventRelay(store, matchingMapper(), idle,
                checkpoints, DESTINATION, MAPPER).relayOnce(10, NOW);
        assertThat(caughtUp.readCount()).isZero();
        assertThat(caughtUp.publishedCount()).isZero();
        assertThat(idle.attempts).isEmpty();
        assertThat(checkpoints.load()).isEqualTo(lastPosition + 1L);
    }

    /**
     * 验证真实 SQL 全局日志中无匹配集成事件的领域事件被跳过，checkpoint 仍推进到末位。
     */
    @Test
    void relayAdvancesPastUnmatchedEventsOnSqlEventStore() {
        MybatisEventStore store = newStore();
        MybatisEventStoreTest.TestAggregateRootId id = new MybatisEventStoreTest.TestAggregateRootId("order-relay-unmatched");
        store.append(ORDER_TYPE, id, ImmutableList.of(new MybatisEventStoreTest.OrderCreatedEvent(id),
                new MybatisEventStoreTest.OrderCreatedEvent(id), new MybatisEventStoreTest.OrderCreatedEvent(id)), 0);
        List<StoredEvent> stored = store.read(ORDER_TYPE, id);
        assertThat(stored).hasSize(3);
        String unmatched = stored.get(1).eventId().asString();

        RecordingBroker broker = new RecordingBroker();
        InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();
        RelayBatchResult result = new IntegrationEventRelay(store, skippingMapper(unmatched), broker,
                checkpoints, DESTINATION, MAPPER).relayOnce(10, NOW);

        assertThat(result.readCount()).isEqualTo(3);
        assertThat(result.publishedCount()).isEqualTo(2);
        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(broker.delivered).extracting(MQOutboxRecord::messageId)
                .containsExactly(stored.get(0).eventId().asString(), stored.get(2).eventId().asString());
        assertThat(checkpoints.load()).isEqualTo(stored.get(2).position() + 1L);
    }

    /**
     * 创建带独立流前缀的真实事件存储。
     *
     * @return 使用独立内存库的 SQL 事件存储
     */
    private static MybatisEventStore newStore() {
        return new MybatisEventStore(TestDatabase.create("jdbc:h2:mem:relay_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1"));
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
    private static IntegrationEventMapper<DomainEvent<?>> skippingMapper(String unmatched) {
        return event -> {
            if (Objects.equals(event.getEventId().asString(), unmatched)) {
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
     * 内存 checkpoint 存储。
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
         * 读取中继恢复时应从何处继续。
         *
         * @return 下一个待处理的事件位置
         */
        @Override
        public long load() {
            return position;
        }

        /**
         * 记录中继完成确认后的下一个读取位置。
         *
         * @param nextPosition 下次从事件存储读取的起点
         */
        @Override
        public void save(long nextPosition) {
            this.position = nextPosition;
        }
    }
}
