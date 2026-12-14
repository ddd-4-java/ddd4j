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

import java.time.Instant;

/**
 * 将集成事件写入可恢复存储的端口。
 *
 * <p>调用方必须把本方法与业务写入放在同一事务中；本端口不发送 Broker，
 * 成功结果通常只能是 {@link PublishResult#STORED_FOR_RETRY}。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@FunctionalInterface
public interface ReliableEventWriter {

    /**
     * 在当前业务事务内追加一条待投递集成事件。
     *
     * @param event       版本化集成事件
     * @param destination Broker 目的地
     * @param availableAt 首次允许投递时间，也可用于延迟事件
     * @return 可恢复写入结果，不表示 Broker 已确认
     */
    PublishResult append(IntegrationEventEnvelope event, String destination, Instant availableAt);
}
