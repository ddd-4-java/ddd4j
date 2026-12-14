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
package io.ddd4j.mq.delivery;

/**
 * 将已领取 Outbox 记录发送到底层 broker 的端口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@FunctionalInterface
public interface MQOutboxSender {

    /**
     * 同步发送一条消息并等待底层 Broker 发布确认。
     *
     * <p>正常返回必须表示 Broker 已确认接收；发送失败或 ACK 结果未知时必须抛出异常，
     * 不得仅记录日志后正常返回。需要非阻塞响应式投递时应使用独立的响应式端口，
     * 不得通过阻塞调用冒充异步。</p>
     *
     * @param record 已携带稳定消息头的 Outbox 记录
     */
    void send(MQOutboxRecord record);
}
