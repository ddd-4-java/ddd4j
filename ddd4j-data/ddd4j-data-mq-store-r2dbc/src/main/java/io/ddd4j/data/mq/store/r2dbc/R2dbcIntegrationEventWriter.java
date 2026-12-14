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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventOutboxMapper;
import io.ddd4j.mq.integration.PublishResult;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;

/**
 * 将版本化集成事件在调用方同一 R2DBC 事务连接内写入 Outbox，不发送 Broker。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcIntegrationEventWriter {

    /**
     * 在业务事务中登记待发消息的发件箱。
     */
    private final R2dbcMQOutboxStore store;
    /**
     * 将集成事件转换为发件箱记录的映射器。
     */
    private final IntegrationEventOutboxMapper mapper;

    /**
     * 创建响应式集成事件写入器。
     *
     * @param store        R2DBC Outbox 存储
     * @param objectMapper 公开协议 JSON 序列化器
     */
    public R2dbcIntegrationEventWriter(R2dbcMQOutboxStore store, ObjectMapper objectMapper) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.mapper = new IntegrationEventOutboxMapper(objectMapper);
    }

    /**
     * 在业务事务中追加事件；返回结果仅表示已写入，不表示事务或 Broker 已确认。
     *
     * @param connection  已开启业务事务的连接
     * @param event       版本化集成事件
     * @param destination Broker 目的地
     * @param availableAt 首次允许投递时间
     * @return 可恢复写入结果
     */
    public Mono<PublishResult> append(Connection connection, IntegrationEventEnvelope event,
                                      String destination, Instant availableAt) {
        return store.append(connection, mapper.toRecord(event, destination, availableAt))
                .thenReturn(PublishResult.STORED_FOR_RETRY);
    }
}
