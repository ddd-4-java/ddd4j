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
package io.ddd4j.data.mq.store.r2dbc.relay;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.core.cqrs.eventstore.AsyncEventStore;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import io.ddd4j.mq.integration.IntegrationEventOutboxMapper;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;

/**
 * 基于 {@link AsyncEventStore} 的响应式可恢复集成事件 Relay。
 *
 * <p>逐事件等待 Broker ACK 后才推进 checkpoint；无匹配事件直接推进；失败、未知 ACK
 * 或取消均不越过当前事件。ACK 后 checkpoint 保存前崩溃允许以相同 messageId 重发，
 * 由 Inbox 去重，不承诺事件源与 Broker 原子提交。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcIntegrationEventRelay {

    /**
     * 按全局位置提供待转发事件的事件存储。
     */
    private final AsyncEventStore eventStore;
    /**
     * 将领域事件转换为可对外发布的集成事件的映射器。
     */
    private final IntegrationEventMapper<DomainEvent<?>> mapper;
    /**
     * 将消息交给代理并接收发布确认的发送器。
     */
    private final ReactiveIntegrationEventSender sender;
    /**
     * 保存中继下次读取位置的检查点仓储。
     */
    private final ReactiveRelayCheckpointStore checkpointStore;
    /**
     * 集成消息发送的目标地址。
     */
    private final String destination;
    /**
     * 将集成事件封装为待发送记录的映射器。
     */
    private final IntegrationEventOutboxMapper outboxMapper;

    /**
     * 创建响应式集成事件 Relay。
     *
     * @param eventStore      提供全局 position 的响应式事件源
     * @param mapper          应用提供的领域事件映射器，返回 null 表示跳过
     * @param sender          响应式 Broker ACK 端口
     * @param checkpointStore 进程外 checkpoint 存储
     * @param destination     Broker 目的地
     * @param objectMapper    公开事件 JSON 序列化器
     */
    public R2dbcIntegrationEventRelay(AsyncEventStore eventStore,
                                      IntegrationEventMapper<DomainEvent<?>> mapper,
                                      ReactiveIntegrationEventSender sender,
                                      ReactiveRelayCheckpointStore checkpointStore,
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
     * 处理一批事件，按序等待 ACK 或无匹配判定后保存位置。
     *
     * @param limit 最多读取的事件数
     * @param now   当前时间，用于公开记录的 availableAt
     * @return 本批结束后的下一个待读位置；空批次返回原位置
     */
    public Mono<Long> relayOnce(int limit, Instant now) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be greater than zero");
        }
        Objects.requireNonNull(now, "now must not be null");
        return Mono.defer(() -> checkpointStore.load())
                .flatMap(from -> eventStore.readAll(from, limit)
                        .concatMap(stored -> {
                            IntegrationEventEnvelope envelope = mapper.map(stored.payload());
                            Mono<Void> delivery = Objects.isNull(envelope) ? Mono.empty()
                                    : Mono.defer(() -> sender.send(
                                    outboxMapper.toRecord(envelope, destination, now)));
                            long nextPosition = stored.position() + 1L;
                            return delivery.then(Mono.defer(() -> checkpointStore.save(nextPosition)))
                                    .thenReturn(nextPosition);
                        })
                        .last()
                        .defaultIfEmpty(from));
    }
}
