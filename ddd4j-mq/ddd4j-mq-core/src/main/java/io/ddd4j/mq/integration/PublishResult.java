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

/**
 * 集成事件处理结果，区分 Broker 发布与可恢复存储，避免把调用返回当成已投递。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public enum PublishResult {
    /**
     * 已由目标 Broker 确认。
     */
    PUBLISHED,
    /**
     * 没有可用发布路由，不能视为成功。
     */
    NO_ROUTE,
    /**
     * 已写入可恢复存储，等待后续投递；不等于 Broker 已确认。
     */
    STORED_FOR_RETRY,
    /**
     * 调用结果未知，例如 ACK 超时或确认丢失，调用方不得盲目改写为成功。
     */
    UNKNOWN
}
