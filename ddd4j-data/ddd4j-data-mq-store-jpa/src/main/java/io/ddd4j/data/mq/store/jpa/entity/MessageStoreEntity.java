package io.ddd4j.data.mq.store.jpa.entity;

import io.ddd4j.data.jpa.entity.AuditEntityBase;
import io.ddd4j.data.jpa.entity.TenantAuditedRow;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * 复用五列审计映射。租户只用于检索，不参与消息唯一键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@MappedSuperclass
// PostgreSQL 不支持 TINYINT。保留消息表原有的 SMALLINT 建表类型，值仍使用基础层的 0 和 1。
@AttributeOverride(name = "deleted", column = @Column(name = "deleted", nullable = false, columnDefinition = "SMALLINT"))
@Getter
@Setter
public abstract class MessageStoreEntity extends AuditEntityBase implements TenantAuditedRow {

    /**
     * 记录所属的租户标识。
     */
    @Column(name = "tenant_id", length = 32, updatable = false)
    private String tenantId;

    /**
     * 由具体的 Inbox 或 Outbox 实体提供行主键。
     */
    protected MessageStoreEntity() {
    }

    /**
     * 为实体回调和批量写入提供同一时区的时间基准。
     *
     * @return 实体回调与批量 JPQL 更新共同使用的 UTC 毫秒时间
     */
    public static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 统一消息表的审计时区和毫秒精度。
     *
     * @return 精确到毫秒的 UTC 时间
     */
    @Override
    protected LocalDateTime auditTime() {
        return utcNow();
    }
}
