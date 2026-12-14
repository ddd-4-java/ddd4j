package io.ddd4j.data.panache.entity;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 沿用脚手架的 Panache 实体继承方式，由具体实体声明主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@MappedSuperclass
@Getter
@Setter
public abstract class AuditEntityBase extends PanacheEntityBase {
    /**
     * 创建者 ID。
     */
    @Column(name = "created_by", nullable = false, updatable = false)
    protected long createdBy;

    /**
     * 创建时间。
     */
    @Column(name = "created_time", nullable = false, updatable = false)
    protected LocalDateTime createdTime;

    /**
     * 最近更新者 ID。
     */
    @Column(name = "updated_by", nullable = false)
    protected long updatedBy;

    /**
     * 最近更新时间。
     */
    @Column(name = "updated_time")
    protected LocalDateTime updatedTime;

    /**
     * 逻辑删除标记，0 表示正常，1 表示已删除。
     */
    @Column(name = "deleted", nullable = false)
    protected byte deleted;

    /**
     * 首次插入时补齐创建时间。
     */
    @PrePersist
    protected void onCreate() {
        if (Objects.isNull(createdTime)) {
            createdTime = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        }
    }

    /**
     * 更新实体时刷新最后更新时间。
     */
    @PreUpdate
    protected void onUpdate() {
        updatedTime = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
