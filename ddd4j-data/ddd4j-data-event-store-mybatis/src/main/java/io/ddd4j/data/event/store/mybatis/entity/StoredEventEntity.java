package io.ddd4j.data.event.store.mybatis.entity;

import io.ddd4j.data.mybatis.entity.TenantAwareEntity;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 事件表的一行。继承租户和审计字段，流版本和全局位置由追加事务分配。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public final class StoredEventEntity extends TenantAwareEntity {
    /**
     * 事件行雪花标识。
     */
    private Long id;
    /**
     * 聚合类型。
     */
    private String aggregateType;
    /**
     * 聚合根的类型化标识。
     */
    private String aggregateId;
    /**
     * 租户内的流版本。
     */
    private long version;
    /**
     * 跨租户的全局位置。
     */
    private long position;
    /**
     * 反序列化使用的领域事件类型。
     */
    private String eventType;
    /**
     * 事件标识。
     */
    private String eventId;
    /**
     * 关联标识。
     */
    private String correlationId;
    /**
     * 上游事件标识。
     */
    private String causationId;
    /**
     * 序列化后的事件载荷。
     */
    private String payload;
    /**
     * 事件发生时间。
     */
    private LocalDateTime timestamp;
}
