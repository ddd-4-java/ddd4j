package io.ddd4j.data.mq.store.mybatis.entity;

import io.ddd4j.data.mybatis.entity.AuditEntityBase;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 发件箱的业务列和投递进度。全局消息标识与自增行主键独立，租户只用于检索。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public final class OutboxRecordEntity extends AuditEntityBase {
    /**
     * 数据库生成的行标识。
     */
    private Long id;
    /**
     * 用于领取和确认的全局消息标识。
     */
    private String messageId;
    /**
     * 消息头记录的租户标识，不参与租约判断。
     */
    private String tenantId;
    /**
     * 数据库中的消息状态码。
     */
    private short status;
    /**
     * 集成消息发送的目标地址。
     */
    private String destination;
    /**
     * 发件箱保存的消息正文。
     */
    private String payload;
    /**
     * 以 JSON 保存的消息头。
     */
    private String headers;
    /**
     * 首次可领取或下次重试的时间。
     */
    private Instant availableAt;
    /**
     * 领取消息的租约持有者。
     */
    private String leaseOwner;
    /**
     * 当前投递租约的截止时间。
     */
    private Instant leaseUntil;
    /**
     * 已进行的投递尝试次数。
     */
    private int attempts;
    /**
     * 最近一次投递失败的原因。
     */
    private String lastError;
    /**
     * 收到发布确认的时间。
     */
    private Instant publishedAt;
}
