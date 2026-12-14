package io.ddd4j.data.panache.entity;

import io.ddd4j.data.jpa.entity.TenantAuditedRow;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

/**
 * 为需要租户隔离的 Panache 业务表提供租户列。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@MappedSuperclass
@Getter
@Setter
public abstract class TenantAwareEntity extends AuditEntityBase implements TenantAuditedRow {
    /**
     * 业务行所属的租户。
     */
    @Column(name = "tenant_id", nullable = false, updatable = false, length = 32)
    protected String tenantId;
}
