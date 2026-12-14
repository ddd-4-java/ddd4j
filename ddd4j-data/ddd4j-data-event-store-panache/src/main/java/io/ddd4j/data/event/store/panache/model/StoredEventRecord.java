package io.ddd4j.data.event.store.panache.model;

import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventId;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;

/**
 * 事件仓储读出的独立快照。仅在事件适配器内使用，业务方仍通过 Core 的 StoredEvent 重放。
 * 行标识与业务聚合标识分别用于物理定位和流查询。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public final class StoredEventRecord extends AggregateRoot<PanacheStoredEventId> {

    /**
     * 事件行雪花标识。
     */
    private Long id;
    /**
     * 事件所属租户。
     */
    private String tenantId;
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
    private Instant timestamp;

    /**
     * 用事件行标识和租户标识组合仓储主键。
     *
     * @return 已持久化事件的租户复合键
     */
    @Override
    public PanacheStoredEventId id() {
        return Objects.isNull(id) ? null : new PanacheStoredEventId(id, tenantId);
    }

}
