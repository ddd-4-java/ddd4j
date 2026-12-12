package io.ddd4j.data.jdbi.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 可由 Jdbi 行映射器与命名参数绑定复用的审计属性。
 */
@Getter
@Setter
public abstract class AuditEntityBase {
    /**
     * 创建者 ID。
     */
    private long createdBy;
    /**
     * 创建时间。
     */
    private LocalDateTime createdTime;
    /**
     * 最近更新者 ID。
     */
    private long updatedBy;
    /**
     * 最后更新时间。
     */
    private LocalDateTime updatedTime;
    /**
     * 删除标记，0 表示正常，1 表示已删除。
     */
    private byte deleted;
}
