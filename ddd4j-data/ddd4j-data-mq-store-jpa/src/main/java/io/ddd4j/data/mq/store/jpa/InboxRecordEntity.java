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
package io.ddd4j.data.mq.store.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Inbox 消费去重记录，consumerId 与 messageId 共同构成数据库唯一键。
 */
@Entity
@Table(name = "ddd4j_mq_inbox")
@IdClass(InboxRecordEntityId.class)
@Getter
@Setter
public class InboxRecordEntity {

    @Id
    @Column(name = "consumer_id", nullable = false, length = 128)
    private String consumerId;

    @Id
    @Column(name = "message_id", nullable = false, length = 128)
    private String messageId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /**
     * JPA 所需无参构造器。
     */
    public InboxRecordEntity() {
    }

    /**
     * 创建消费去重记录。
     *
     * @param consumerId  稳定消费者标识
     * @param messageId   稳定消息标识
     * @param processedAt 首次处理时间
     */
    public InboxRecordEntity(String consumerId, String messageId, Instant processedAt) {
        this.consumerId = consumerId;
        this.messageId = messageId;
        this.processedAt = processedAt;
    }
}
