package io.ddd4j.data.mybatisplus.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import io.ddd4j.annotation.orm.TenantId;
import lombok.Getter;
import lombok.Setter;

/**
 * 在审计字段之外增加租户标识，具体实体通过原生映射声明主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public abstract class TenantAwareEntity extends AuditEntityBase {

    /**
     * 业务行所属租户。常规更新仅修改该租户内的业务字段。
     */
    @TenantId
    @TableField(value = "tenant_id", updateStrategy = FieldStrategy.NEVER)
    protected String tenantId;

}
