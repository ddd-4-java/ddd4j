package io.ddd4j.data.mq.store.panache.model;

import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 待发消息的行快照，持久化标识与消息投递语义分开处理。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public final class OutboxRecord extends AggregateRoot<Long> {

    /**
     * 数据库生成的行标识。
     */
    private Long id;
    /**
     * 记录所属租户。
     */
    private String tenantId;
    /**
     * 全局消息标识。
     */
    private String messageId;
    /**
     * 消息目的地。
     */
    private String destination;
    /**
     * 消息内容。
     */
    private String payload;
    /**
     * 消息头 JSON。
     */
    private String headers;
    /**
     * 投递状态。
     */
    private MQOutboxStatus status;
    /**
     * 下次可领取时间。
     */
    private Instant availableAt;
    /**
     * 租约持有者。
     */
    private String leaseOwner;
    /**
     * 租约截止时间。
     */
    private Instant leaseUntil;
    /**
     * 尝试次数。
     */
    private int attempts;
    /**
     * 最近一次错误。
     */
    private String lastError;
    /**
     * 确认时间。
     */
    private Instant publishedAt;

    @Override
    public Long id() {
        return id;
    }
}
