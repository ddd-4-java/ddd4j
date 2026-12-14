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

import io.ddd4j.mq.delivery.MQOutboxRecord;
import reactor.core.publisher.Mono;

/**
 * 响应式发送集成事件并以完成信号表示 Broker 已确认的端口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@FunctionalInterface
public interface ReactiveIntegrationEventSender {

    /**
     * 发布一条集成事件。
     *
     * @param record 使用稳定 messageId 的公开事件记录
     * @return Broker ACK 完成信号；失败或结果未知必须发出错误，不得正常完成
     */
    Mono<Void> send(MQOutboxRecord record);
}
