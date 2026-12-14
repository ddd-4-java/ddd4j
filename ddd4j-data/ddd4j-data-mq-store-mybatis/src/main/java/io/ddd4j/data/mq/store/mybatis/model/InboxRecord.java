package io.ddd4j.data.mq.store.mybatis.model;

import io.ddd4j.core.ddd.model.AggregateRoot;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 消费登记的行快照，持久化标识与消息投递语义分开处理。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public final class InboxRecord extends AggregateRoot<Long> {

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
     * 消费方标识。
     */
    private String consumerId;
    /**
     * 消费时间。
     */
    private Instant processedAt;

    @Override
    public Long id() {
        return id;
    }
}
