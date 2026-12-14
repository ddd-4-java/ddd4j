package io.ddd4j.data.r2dbc.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 供响应式行映射与参数绑定复用的审计属性。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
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
