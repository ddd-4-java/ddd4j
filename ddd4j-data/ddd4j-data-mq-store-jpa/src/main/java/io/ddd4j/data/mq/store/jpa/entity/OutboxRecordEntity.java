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
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Outbox 可靠投递记录的数据库映射，行主键由数据库生成，消息标识独立去重。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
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

    /**
     * 数据库生成的记录主键。
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /**
     * 跨重试保持不变的全局消息标识。
     */
    @Column(name = "msg_id", nullable = false, length = 128)
    private String messageId;

    /**
     * 集成消息发送的目标地址。
     */
    @Column(name = "destination", nullable = false, length = 512)
    private String destination;

    /**
     * 序列化后的消息正文。
     */
    @Column(name = "message_body", nullable = false, columnDefinition = "TEXT")
    private String payload;

    /**
     * 以 JSON 保存的消息头。
     */
    @Column(name = "message_headers", columnDefinition = "TEXT")
    private String headers;

    /**
     * 消息当前的投递状态。
     */
    @Convert(converter = MQOutboxStatusConverter.class)
    @Column(name = "status", nullable = false)
    private MQOutboxStatus status;

    /**
     * 首次可领取或下次重试的时间。
     */
    @Column(name = "next_retry_time", nullable = false)
    private Instant availableAt;

    /**
     * 当前持有派发租约的执行者。
     */
    @Column(name = "lease_owner", length = 128)
    private String leaseOwner;

    /**
     * 当前投递租约的截止时间。
     */
    @Column(name = "lease_expire_time")
    private Instant leaseUntil;

    /**
     * 已进行的投递尝试次数。
     */
    @Column(name = "attempt_count", nullable = false)
    private int attempts;

    /**
     * 最近一次投递失败的原因。
     */
    @Column(name = "error_msg", columnDefinition = "TEXT")
    private String lastError;

    /**
     * 收到发布确认的时间。
     */
    @Column(name = "published_time")
    private Instant publishedAt;

    /**
     * JPA Provider 使用的无参构造器；业务写入由 OutboxRecordEntityMapper 完成。
     */
    public OutboxRecordEntity() {
    }
}
