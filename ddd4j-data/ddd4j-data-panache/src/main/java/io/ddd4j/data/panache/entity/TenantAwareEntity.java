package io.ddd4j.data.panache.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

/** 为需要租户隔离的 Panache 业务表提供租户列。 */
@MappedSuperclass
@Getter
@Setter
public abstract class TenantAwareEntity extends AuditEntityBase {
    /** 业务行所属的租户。 */
    @Column(name = "tenant_id", nullable = false, updatable = false, length = 32)
    protected String tenantId;
}
