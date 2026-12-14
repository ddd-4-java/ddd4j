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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.mq.delivery.MQOutboxStore;

import java.time.Instant;
import java.util.Objects;

/**
 * 将版本化集成事件转换成通用 Outbox 记录，复用现有存储与派发协议。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class OutboxIntegrationEventWriter implements ReliableEventWriter {

    /**
     * 在业务事务中登记待发消息的发件箱。
     */
    private final MQOutboxStore store;
    /**
     * 将集成事件转换为发件箱记录的映射器。
     */
    private final IntegrationEventOutboxMapper mapper;

    /**
     * 使用业务事务对应的 Outbox 存储和公开 JSON 序列化器创建写入器。
     *
     * @param store        Outbox 持久化端口，必须与业务写入使用同一事务
     * @param objectMapper 公开协议序列化器，不包含不受控 Java 类型实例化规则
     */
    public OutboxIntegrationEventWriter(MQOutboxStore store, ObjectMapper objectMapper) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.mapper = new IntegrationEventOutboxMapper(objectMapper);
    }

    /**
     * 将事件写入 Outbox；本方法不发送 Broker，也不承担提交事务的职责。
     *
     * @param event       版本化集成事件
     * @param destination Broker 目的地
     * @param availableAt 首次允许投递时间
     * @return 已持久化等待重试的结果
     */
    @Override
    public PublishResult append(IntegrationEventEnvelope event, String destination, Instant availableAt) {
        store.append(mapper.toRecord(event, destination, availableAt));
        return PublishResult.STORED_FOR_RETRY;
    }
}
