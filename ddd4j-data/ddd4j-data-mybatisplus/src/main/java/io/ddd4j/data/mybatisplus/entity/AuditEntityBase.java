package io.ddd4j.data.mybatisplus.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 使用 MyBatis-Plus 字段填充和逻辑删除的业务表审计基类。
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
    @TableField(value = "created_by", updateStrategy = FieldStrategy.NEVER)
    protected long createdBy;

    /**
     * 创建时间，插入前由会话工厂配置的填充处理器补齐。
     */
    @TableField(value = "created_time", fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    protected LocalDateTime createdTime;

    /**
     * 最近更新者 ID，未提供操作人时为 0。
     */
    @TableField("updated_by")
    protected long updatedBy;

    /**
     * 最近更新时间，首次插入默认留空。
     */
    @TableField(value = "updated_time", fill = FieldFill.UPDATE)
    protected LocalDateTime updatedTime;

    /**
     * 逻辑删除标记，0 表示未删除，1 表示已删除。
     */
    @TableLogic(value = "0", delval = "1")
    @TableField("deleted")
    protected byte deleted;

}
