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
package io.ddd4j.data.mq.store.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Inbox 消费去重记录，行主键由数据库生成，消费者与消息标识共同去重。
 */
@Entity
@Table(name = "ddd4j_mq_inbox",
        uniqueConstraints = @UniqueConstraint(name = "uk_inbox_consumer_msg", columnNames = {"consumer_id", "msg_id"}),
        indexes = @Index(name = "idx_inbox_tenant_time", columnList = "tenant_id,processed_time"))
@Getter
@Setter
public class InboxRecordEntity extends MessageStoreEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "consumer_id", nullable = false, length = 128)
    private String consumerId;

    @Column(name = "msg_id", nullable = false, length = 128)
    private String messageId;

    @Column(name = "processed_time", nullable = false)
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
