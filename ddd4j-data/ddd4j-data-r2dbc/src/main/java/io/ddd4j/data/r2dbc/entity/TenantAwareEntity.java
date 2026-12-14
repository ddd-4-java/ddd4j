package io.ddd4j.data.r2dbc.entity;

import lombok.Getter;
import lombok.Setter;

/**
 * 同时保存审计状态和当前业务行的租户。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public abstract class TenantAwareEntity extends AuditEntityBase {
    /**
     * 业务行所属的租户。
     */
    private String tenantId;
}
