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
package io.ddd4j.data.event.store.jpa.entity;

import io.ddd4j.core.constant.EventStoreConstants;
import jakarta.persistence.*;

import java.time.Instant;

/**
 * 事件存储 JPA 实体——映射统一 schema {@code DDD4J_EVENT_STORE}。
 *
 * <p>主键为 {@code (aggregate_type, aggregate_id, version)} 复合键，
 * {@code position} 全局单调递增且唯一。
 * 与 R2DBC 模块共用同一张表，保证跨运行时数据一致性。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
@Entity
@Table(name = EventStoreConstants.TABLE_NAME, uniqueConstraints = {
        @UniqueConstraint(name = "uk_event_store_position", columnNames = EventStoreConstants.COLUMN_POSITION)
})
@IdClass(StoredEventEntityId.class)
public class StoredEventEntity {

    /**
     * 用于区分聚合类型的逻辑名称。
     */
    @Id
    @Column(name = EventStoreConstants.COLUMN_AGGREGATE_TYPE, nullable = false, length = 255)
    private String aggregateType;

    /**
     * 事件所属聚合根的标识。
     */
    @Id
    @Column(name = EventStoreConstants.COLUMN_AGGREGATE_ID, nullable = false, length = 255)
    private String aggregateId;

    /**
     * 当前事件在所属聚合流中的版本。
     */
    @Id
    @Column(name = EventStoreConstants.COLUMN_VERSION, nullable = false)
    private long version;

    /**
     * 当前事件在事件表全局读取顺序中的位置。
     */
    @Column(name = EventStoreConstants.COLUMN_POSITION, nullable = false)
    private long position;

    /**
     * 用于恢复实际负载 Java 类型的事件类型名。
     */
    @Column(name = EventStoreConstants.COLUMN_EVENT_TYPE, nullable = false, length = 512)
    private String eventType;

    /**
     * 领域事件标识。
     */
    @Column(name = EventStoreConstants.COLUMN_EVENT_ID, length = 64)
    private String eventId;

    /**
     * 用于关联同一次操作产生的事件或消息的标识。
     */
    @Column(name = EventStoreConstants.COLUMN_CORRELATION_ID, length = 64)
    private String correlationId;

    /**
     * 触发该领域事件产生的上游事件标识。
     */
    @Column(name = EventStoreConstants.COLUMN_CAUSATION_ID, length = 64)
    private String causationId;

    /**
     * 事件载荷 JSON 文本。使用可与 MyBatis/R2DBC 共享的 SQL TEXT 类型。
     */
    @Column(name = EventStoreConstants.COLUMN_PAYLOAD, nullable = false, columnDefinition = "TEXT")
    private String payload;

    /**
     * 当前事件发生的时间。
     */
    @Column(name = EventStoreConstants.COLUMN_TIMESTAMP, nullable = false)
    private Instant timestamp;

    /**
     * 创建空的StoredEventEntity实例，供 JPA 或序列化框架使用。
     */
    public StoredEventEntity() {
    }

    /**
     * 返回聚合标识。
     *
     * @return 聚合标识
     */
    public String getAggregateId() {
        return aggregateId;
    }

    /**
     * 设置聚合标识。
     *
     * @param aggregateId 聚合标识
     */
    public void setAggregateId(String aggregateId) {
        this.aggregateId = aggregateId;
    }

    /**
     * 返回聚合类型。
     *
     * @return 聚合类型
     */
    public String getAggregateType() {
        return aggregateType;
    }

    /**
     * 设置聚合类型。
     *
     * @param aggregateType 聚合类型
     */
    public void setAggregateType(String aggregateType) {
        this.aggregateType = aggregateType;
    }

    /**
     * 返回事件版本。
     *
     * @return 事件版本
     */
    public long getVersion() {
        return version;
    }

    /**
     * 设置事件版本。
     *
     * @param version 事件版本
     */
    public void setVersion(long version) {
        this.version = version;
    }

    /**
     * 返回全局位置。
     *
     * @return 全局位置
     */
    public long getPosition() {
        return position;
    }

    /**
     * 设置全局位置。
     *
     * @param position 全局位置
     */
    public void setPosition(long position) {
        this.position = position;
    }

    /**
     * 返回事件类型。
     *
     * @return 事件类型
     */
    public String getEventType() {
        return eventType;
    }

    /**
     * 设置事件类型。
     *
     * @param eventType 事件类型
     */
    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    /**
     * 返回事件标识。
     *
     * @return 事件标识
     */
    public String getEventId() {
        return eventId;
    }

    /**
     * 设置事件标识。
     *
     * @param eventId 事件标识
     */
    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    /**
     * 返回关联标识。
     *
     * @return 关联标识
     */
    public String getCorrelationId() {
        return correlationId;
    }

    /**
     * 设置关联标识。
     *
     * @param correlationId 关联标识
     */
    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    /**
     * 返回因果标识。
     *
     * @return 因果标识
     */
    public String getCausationId() {
        return causationId;
    }

    /**
     * 设置因果标识。
     *
     * @param causationId 因果标识
     */
    public void setCausationId(String causationId) {
        this.causationId = causationId;
    }

    /**
     * 返回事件载荷。
     *
     * @return 事件载荷
     */
    public String getPayload() {
        return payload;
    }

    /**
     * 设置事件载荷。
     *
     * @param payload 事件载荷
     */
    public void setPayload(String payload) {
        this.payload = payload;
    }

    /**
     * 返回事件时间。
     *
     * @return 事件时间
     */
    public Instant getTimestamp() {
        return timestamp;
    }

    /**
     * 设置事件时间。
     *
     * @param timestamp 事件时间
     */
    public void setTimestamp(Instant timestamp) {
        this.timestamp = timestamp;
    }
}
