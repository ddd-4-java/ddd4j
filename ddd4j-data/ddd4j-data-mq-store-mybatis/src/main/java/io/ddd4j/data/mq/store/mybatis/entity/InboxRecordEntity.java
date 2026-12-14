package io.ddd4j.data.mq.store.mybatis.entity;

import io.ddd4j.data.mybatis.entity.AuditEntityBase;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 消息表的写入行。租户仅供检索，不能参与消息去重和租约条件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public final class InboxRecordEntity extends AuditEntityBase {

    /**
     * 供审计查询使用的租户。
     */
    private String tenantId;
    /**
     * 数据库生成的主键。
     */
    private Long id;
    /**
     * 消费方标识。
     */
    private String consumerId;
    /**
     * 全局消息标识。
     */
    private String messageId;
    /**
     * 首次消费时间。
     */
    private Instant processedAt;
}
