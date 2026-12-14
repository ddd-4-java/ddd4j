package io.ddd4j.data.event.store.r2dbc.entity;

import io.ddd4j.data.r2dbc.entity.TenantAwareEntity;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 响应式事件表的行快照，在驱动释放 Row 之前复制全部事件字段。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public final class StoredEventEntity extends TenantAwareEntity {

    /**
     * 事件行的雪花标识。
     */
    private Long id;
    /**
     * 事件流的聚合类型。
     */
    private String aggregateType;
    /**
     * 包含类型前缀的聚合标识。
     */
    private String aggregateId;
    /**
     * 当前租户内的流版本。
     */
    private long version;
    /**
     * 所有租户共享的全局位置。
     */
    private long position;
    /**
     * 反序列化载荷使用的事件类名。
     */
    private String eventType;
    /**
     * 事件唯一标识。
     */
    private String eventId;
    /**
     * 关联同一业务流程的标识。
     */
    private String correlationId;
    /**
     * 触发本事件的上游事件标识。
     */
    private String causationId;
    /**
     * 事件序列化后的载荷。
     */
    private String payload;
    /**
     * 事件发生时间，按 UTC 存储。
     */
    private LocalDateTime timestamp;
}
