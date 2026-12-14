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

import io.ddd4j.mq.delivery.MQOutboxStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Convert;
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
 * Outbox 可靠投递记录的数据库映射，行主键由数据库生成，消息标识独立去重。
 */
@Entity
@Table(name = "ddd4j_mq_outbox",
        uniqueConstraints = @UniqueConstraint(name = "uk_outbox_msg", columnNames = "msg_id"),
        indexes = {
                @Index(name = "idx_outbox_status_retry", columnList = "status,deleted,next_retry_time,msg_id"),
                @Index(name = "idx_outbox_status_lease", columnList = "status,deleted,lease_expire_time"),
                @Index(name = "idx_outbox_tenant_time", columnList = "tenant_id,created_time")
        })
@Getter
@Setter
public class OutboxRecordEntity extends MessageStoreEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "msg_id", nullable = false, length = 128)
    private String messageId;

    @Column(name = "destination", nullable = false, length = 512)
    private String destination;

    @Column(name = "message_body", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "message_headers", columnDefinition = "TEXT")
    private String headers;

    @Convert(converter = MQOutboxStatusConverter.class)
    @Column(name = "status", nullable = false)
    private MQOutboxStatus status;

    @Column(name = "next_retry_time", nullable = false)
    private Instant availableAt;

    @Column(name = "lease_owner", length = 128)
    private String leaseOwner;

    @Column(name = "lease_expire_time")
    private Instant leaseUntil;

    @Column(name = "attempt_count", nullable = false)
    private int attempts;

    @Column(name = "error_msg", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "published_time")
    private Instant publishedAt;

    /**
     * JPA Provider 使用的无参构造器；业务写入由 OutboxRecordEntityMapper 完成。
     */
    public OutboxRecordEntity() {
    }
}
