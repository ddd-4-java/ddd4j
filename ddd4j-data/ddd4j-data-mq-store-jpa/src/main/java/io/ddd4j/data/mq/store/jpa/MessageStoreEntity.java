package io.ddd4j.data.mq.store.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Inbox 与 Outbox 共用的表审计字段。 */
@MappedSuperclass
@Getter
@Setter
abstract class MessageStoreEntity {

    @Column(name = "tenant_id", length = 32, updatable = false)
    private String tenantId;

    @Column(name = "created_by", nullable = false, updatable = false)
    private long createdBy;

    @Column(name = "created_time", nullable = false, updatable = false)
    private Instant createdTime;

    @Column(name = "updated_by", nullable = false)
    private long updatedBy;

    @Column(name = "updated_time")
    private Instant updatedTime;

    @Column(name = "deleted", nullable = false)
    private short deleted;

    /**
     * 首次持久化时记录毫秒精度的创建时间。
     */
    @PrePersist
    protected void onCreate() {
        createdTime = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
