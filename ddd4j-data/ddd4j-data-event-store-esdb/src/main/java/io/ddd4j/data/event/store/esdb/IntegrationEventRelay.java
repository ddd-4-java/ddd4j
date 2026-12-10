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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQOutboxSender;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import io.ddd4j.mq.integration.IntegrationEventOutboxMapper;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * EventStoreDB 可恢复的集成事件 Relay（ADR-0007 第 3 节，不引入 XA）。
 *
 * <p>按全局 position 续读领域事件，由应用提供的 {@link IntegrationEventMapper} 映射为
 * {@link IntegrationEventEnvelope}，经现有 {@link MQOutboxSender} 发往 Broker 并等待 ACK，
 * 之后才保存 checkpoint。失败或 ACK 结果未知（两者都以发送端口抛出异常表达）时不越过该事件推进；
 * mapper 返回 {@code null} 表示无匹配集成事件，跳过发送但仍按源 position 推进。
 *
 * <p>本类不承诺 EventStoreDB 与 Broker 原子提交：发送成功但 checkpoint 保存前崩溃会以相同
 * messageId 重发，由消费端 Inbox 去重，重复投递是允许语义。装配方需保证同一 Relay
 * （同一 checkpoint 存储）同一时刻只有一个活跃实例。
 */
@Slf4j
public final class IntegrationEventRelay {

    /**
     * 按全局 position 读取领域事件的事件源。
     */
    private final EventStore eventStore;
    /**
     * 应用侧领域事件到集成事件的映射器，返回 {@code null} 表示无匹配。
     */
    private final IntegrationEventMapper<DomainEvent<?>> mapper;
    /**
     * 发送集成事件并等待 Broker ACK 的现有端口。
     */
    private final MQOutboxSender sender;
    /**
     * 持久化全局 position 水位的检查点存储。
     */
    private final RelayCheckpointStore checkpointStore;
    /**
     * 所有中继事件发布到的 Broker 目的地。
     */
    private final String destination;
    /**
     * 序列化集成事件信封的公开协议映射器。
     */
    private final IntegrationEventOutboxMapper outboxMapper;

    /**
     * 装配连接到事件源与 Broker 的集成事件 Relay。
     *
     * @param eventStore      提供全局 position 续读的事件源
     * @param mapper          应用提供的领域事件映射器
     * @param sender          现有 Broker 发布端口
     * @param checkpointStore checkpoint 持久化端口
     * @param destination     Broker 目的地
     * @param objectMapper    集成事件信封的 JSON 序列化器
     */
    public IntegrationEventRelay(EventStore eventStore, IntegrationEventMapper<DomainEvent<?>> mapper,
                                 MQOutboxSender sender, RelayCheckpointStore checkpointStore,
                                 String destination, ObjectMapper objectMapper) {
        this.eventStore = Objects.requireNonNull(eventStore, "eventStore must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.sender = Objects.requireNonNull(sender, "sender must not be null");
        this.checkpointStore = Objects.requireNonNull(checkpointStore, "checkpointStore must not be null");
        if (StrKit.isBlank(destination)) {
            throw new IllegalArgumentException("destination must not be blank");
        }
        this.destination = destination;
        this.outboxMapper = new IntegrationEventOutboxMapper(objectMapper);
    }

    /**
     * 中继一批事件并按 ACK 结果推进 checkpoint。
     *
     * <p>逐事件处理：映射无匹配则跳过；映射成功则发送并等待 Broker ACK；两者都以该事件
     * position 加一保存 checkpoint。任一事件发送失败或 ACK 结果未知时抛出原异常，checkpoint
     * 停在最后已确认事件之后，下一轮调用从该水位续读。
     *
     * @param limit 本批最多读取的领域事件数
     * @param now   当前时间，用于消息首次可投递时间
     * @return 本批读取、发布、跳过与位置推进结果
     * @throws IllegalArgumentException limit 小于 1
     * @throws RuntimeException         Broker 发布失败或 ACK 结果未知
     */
    public RelayBatchResult relayOnce(int limit, Instant now) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be greater than zero");
        }
        Objects.requireNonNull(now, "now must not be null");
        long from = checkpointStore.load();
        List<StoredEvent> batch = eventStore.readAll(from, limit);
        long nextPosition = from;
        int published = 0;
        int skipped = 0;
        for (StoredEvent stored : batch) {
            IntegrationEventEnvelope envelope = mapper.map(stored.payload());
            if (Objects.isNull(envelope)) {
                skipped++;
            } else {
                publish(stored, envelope, now);
                published++;
            }
            // Broker ACK（或无匹配跳过）之后才保存 checkpoint，保证不越过未确认事件。
            nextPosition = stored.position() + 1;
            checkpointStore.save(nextPosition);
        }
        return new RelayBatchResult(batch.size(), published, skipped, nextPosition);
    }

    /**
     * 将一条集成事件交给 Broker 发送端口并等待 ACK。
     *
     * @param stored   当前领域事件，用于失败诊断中的 position
     * @param envelope 待发布的集成事件
     * @param now      当前时间
     * @throws RuntimeException 发送失败或 ACK 结果未知时原样抛出
     */
    private void publish(StoredEvent stored, IntegrationEventEnvelope envelope, Instant now) {
        try {
            sender.send(outboxMapper.toRecord(envelope, destination, now));
        } catch (RuntimeException exception) {
            log.warn("Integration event relay publish failed at position {} with messageId {}",
                    stored.position(), envelope.eventId(), exception);
            throw exception;
        }
    }
}
