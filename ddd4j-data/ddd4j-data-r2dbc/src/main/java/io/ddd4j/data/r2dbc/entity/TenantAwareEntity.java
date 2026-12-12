package io.ddd4j.data.r2dbc.entity;

import lombok.Getter;
import lombok.Setter;

/** 同时保存审计状态和当前业务行的租户。 */
@Getter
@Setter
public abstract class TenantAwareEntity extends AuditEntityBase {
    /** 业务行所属的租户。 */
    private String tenantId;
}
