package io.ddd4j.data.mybatis.entity;

import io.ddd4j.annotation.orm.OnCreate;
import io.ddd4j.annotation.orm.OnUpdate;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 原生 MyBatis 业务表的审计字段。列映射和逻辑删除由 Mapper SQL 声明。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public abstract class AuditEntityBase {

    /**
     * 创建者 ID，未提供操作人时为 0。
     */
    protected long createdBy;

    /**
     * 创建时间，仓储首次插入时补齐未赋值的时间。
     */
    @OnCreate
    protected LocalDateTime createdTime;

    /**
     * 最近更新者 ID，未提供操作人时为 0。
     */
    protected long updatedBy;

    /**
     * 最近更新时间，首次插入默认留空。
     */
    @OnUpdate
    protected LocalDateTime updatedTime;

    /**
     * 逻辑删除标记，0 表示未删除，1 表示已删除。
     */
    protected byte deleted;
}
