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
package io.ddd4j.data.event.store.panache.entity;

import io.ddd4j.core.constant.EventStoreConstants;
import io.ddd4j.data.jpa.entity.TenantAuditedRow;
import io.ddd4j.data.panache.entity.AuditEntityBase;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Panache 保持原生公有字段风格，物理标识与流唯一键同 JPA 事件表。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Entity
@Table(name = EventStoreConstants.TABLE_NAME, uniqueConstraints = {
        @UniqueConstraint(name = "uk_event_store_stream_version", columnNames = {
                "tenant_id", EventStoreConstants.COLUMN_AGGREGATE_TYPE,
                EventStoreConstants.COLUMN_AGGREGATE_ID, EventStoreConstants.COLUMN_VERSION}),
        @UniqueConstraint(name = "uk_position", columnNames = EventStoreConstants.COLUMN_POSITION)
})
@IdClass(PanacheStoredEventId.class)
public class PanacheStoredEventEntity extends AuditEntityBase implements TenantAuditedRow {

    /**
     * 租户内唯一的事件行标识。
     */
    @Id
    @Column(name = "id", nullable = false)
    public Long id;

    /**
     * 事件的租户列属于联合主键，不能覆盖普通业务实体中的非主键列。
     */
    @Getter
    @Setter
    @Id
    @Column(name = "tenant_id", nullable = false, length = 32)
    public String tenantId;

    /**
     * 聚合类型。
     */
    @Column(name = EventStoreConstants.COLUMN_AGGREGATE_TYPE, nullable = false, length = 255)
    public String aggregateType;

    /**
     * 聚合根标识。
     */
    @Column(name = EventStoreConstants.COLUMN_AGGREGATE_ID, nullable = false, length = 255)
    public String aggregateId;

    /**
     * 聚合内版本号（从 1 起递增）。
     */
    @Column(name = EventStoreConstants.COLUMN_VERSION, nullable = false)
    public long version;

    /**
     * 全局流位置（应用层分配，唯一约束）。
     */
    @Column(name = EventStoreConstants.COLUMN_POSITION, nullable = false)
    public long position;

    /**
     * 事件类型全限定名（用于反序列化还原）。
     */
    @Column(name = EventStoreConstants.COLUMN_EVENT_TYPE, nullable = false, length = 512)
    public String eventType;

    /**
     * 事件 ID（可选）。
     */
    @Column(name = EventStoreConstants.COLUMN_EVENT_ID, length = 64)
    public String eventId;

    /**
     * 序列化事件载荷（可与其余 EventStore adapter 共享的 JSON TEXT）。
     */
    @Column(name = EventStoreConstants.COLUMN_PAYLOAD, nullable = false, columnDefinition = "TEXT")
    public String payload;

    /**
     * 关联事件标识（可选）。
     */
    @Column(name = EventStoreConstants.COLUMN_CORRELATION_ID, length = 64)
    public String correlationId;

    /**
     * 因果事件标识（可选）。
     */
    @Column(name = EventStoreConstants.COLUMN_CAUSATION_ID, length = 64)
    public String causationId;

    /**
     * 事件存储时间。
     */
    @Column(name = EventStoreConstants.COLUMN_TIMESTAMP, nullable = false)
    public Instant timestamp;

}
