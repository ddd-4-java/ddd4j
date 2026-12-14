package io.ddd4j.data.mybatis.entity;

import io.ddd4j.annotation.orm.TenantId;
import lombok.Getter;
import lombok.Setter;

/**
 * 在审计字段之外增加租户标识，具体实体由 Mapper 声明主键和生成策略。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public abstract class TenantAwareEntity extends AuditEntityBase {

    /**
     * 业务行所属租户。
     */
    @TenantId
    protected String tenantId;

}
