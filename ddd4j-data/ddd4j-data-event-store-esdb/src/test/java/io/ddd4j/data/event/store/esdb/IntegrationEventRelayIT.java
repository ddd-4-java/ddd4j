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
package io.ddd4j.data.event.store.esdb;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.eventstore.dbclient.EventStoreDBClient;
import com.eventstore.dbclient.EventStoreDBConnectionString;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxSender;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 集成事件 Relay 对真实 EventStoreDB 的恢复验证。
 *
 * <p>覆盖 ADR-0007 的关键承诺：按全局 position 续读、Broker 失败后从 checkpoint 恢复且不跳过、
 * 无匹配事件推进，以及真实 ESDB 对末位 position 加一这一追平位点的读取行为。
 */
@Testcontainers(disabledWithoutDocker = true)
class IntegrationEventRelayIT {

    /**
     * 为当前集成测试提供隔离服务的容器。
     */
    @Container
    static final GenericContainer<?> ESDB = new GenericContainer<>(DockerImageName.parse("eventstore/eventstore:24.10.0-bookworm-slim"))
            .withExposedPorts(2113)
            // MEM_DB 测试不验证跨容器持久性；隔离临时锁文件与测试数据。
            .withTmpFs(ImmutableMap.of("/tmp", "rw,mode=1777",
                    "/var/lib/eventstore", "rw,uid=1000,gid=1000,mode=0700"))
            .withEnv("EVENTSTORE_CLUSTER_SIZE", "1")
            .withEnv("EVENTSTORE_RUN_PROJECTIONS", "All")
            .withEnv("EVENTSTORE_START_STANDARD_PROJECTIONS", "true")
            .withEnv("EVENTSTORE_INSECURE", "true")
            .withEnv("EVENTSTORE_MEM_DB", "true")
            .waitingFor(Wait.forHttp("/health/live").forPort(2113)
                    .forStatusCodeMatching(status -> status >= 200 && status < 300))
            .withStartupTimeout(Duration.ofMinutes(2));
    /**
     * 测试事件流中使用的聚合类型名称。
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
     * 发送与接收测试请求的客户端。
     */
    private static EventStoreDBClient client;

    /**
     * 测试前依次初始化<code>client</code>。
     */
    @BeforeAll
    static void createClient() {
        client = EventStoreDBClient.create(EventStoreDBConnectionString.parseOrThrow(
                "esdb://" + ESDB.getHost() + ":" + ESDB.getMappedPort(2113)
                        + "?tls=false&maxDiscoverAttempts=3"));
    }

    /**
     * 测试后依次关闭<code>client</code>。
     */
    @AfterAll
    static void closeClient() {
        if (Objects.nonNull(client)) {
            client.shutdown();
        }
    }

    /**
     * 验证 Broker 失败后 Relay 从 checkpoint 续读补齐未确认事件，追平后再读真实 ESDB 的
     * 末位 position 加一位点返回空批次且不推进。
     */
    @Test
    void relayRecoversAfterBrokerFailureAndCatchesUpOnRealEventStoreDb() {
        EsdbEventStore store = newStore();
        EsdbEventStoreIT.TestId id = new EsdbEventStoreIT.TestId("order-relay-recover");
        store.append(ORDER_TYPE, id, ImmutableList.of(new EsdbEventStoreIT.TestEvent(id),
                new EsdbEventStoreIT.TestEvent(id), new EsdbEventStoreIT.TestEvent(id)), 0);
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
     * 验证真实 ESDB 全局日志中无匹配集成事件的领域事件被跳过，checkpoint 仍推进到末位。
     */
    @Test
    void relayAdvancesPastUnmatchedEventsOnRealEventStoreDb() {
        EsdbEventStore store = newStore();
        EsdbEventStoreIT.TestId id = new EsdbEventStoreIT.TestId("order-relay-unmatched");
        store.append(ORDER_TYPE, id, ImmutableList.of(new EsdbEventStoreIT.TestEvent(id),
                new EsdbEventStoreIT.TestEvent(id), new EsdbEventStoreIT.TestEvent(id)), 0);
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
     * @return 连接容器的 ESDB 事件存储
     */
    private static EsdbEventStore newStore() {
        return new EsdbEventStore(client, "relay-it-" + System.nanoTime() + "-");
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
     */
    private static final class InMemoryCheckpointStore implements RelayCheckpointStore {

        /**
         * 下一个待读 position。
         */
        private long position;

        @Override
        public long load() {
            return position;
        }

        @Override
        public void save(long nextPosition) {
            this.position = nextPosition;
        }
    }
}
