package io.ddd4j.data.mq.store.jpa.repository;

import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.mq.delivery.MQOutboxStatus;

import java.time.Instant;
import java.util.List;
import java.util.OptionalInt;

/**
 * 发件箱记录的条件写入。每次状态变更都在数据库校验租约，重排还需匹配读取的尝试次数。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface JpaOutboxRecordRepository {

    /**
     * 写入业务事务中的待发记录并刷新。
     *
     * @param row 待发消息
     * @return 已刷入当前事务的实体
     */
    OutboxRecordEntity insertData(OutboxRecordEntity row);

    /**
     * 限量领取可派发记录，跳过被其他派发器抢先领取的行。
     *
     * @param leaseOwner 本次领取的持有者
     * @param now        领取时间
     * @param leaseUntil 租约到期时间
     * @param limit      数量上限
     * @return 本事务确实取得租约的记录
     */
    List<OutboxRecordEntity> claim(String leaseOwner, Instant now, Instant leaseUntil, int limit);

    /**
     * 确认仍由当前持有者领取的消息。
     *
     * @param messageId   全局消息标识
     * @param leaseOwner  租约持有者
     * @param publishedAt 确认时间
     * @return 是否成功更新
     */
    boolean markPublished(String messageId, String leaseOwner, Instant publishedAt);

    /**
     * 查询当前有效租约的尝试次数。
     *
     * @param messageId  全局消息标识
     * @param leaseOwner 租约持有者
     * @param failedAt   失败时间
     * @return 失去租约时为空
     */
    OptionalInt currentAttempts(String messageId, String leaseOwner, Instant failedAt);

    /**
     * 按原租约和尝试次数条件更新，避免覆盖新一轮领取。
     *
     * @param messageId       全局消息标识
     * @param leaseOwner      租约持有者
     * @param failedAt        失败时间
     * @param currentAttempts 决策时的尝试次数
     * @param nextStatus      重新待发或死信
     * @param nextAvailableAt 下次允许投递的时间
     * @param lastError       最近失败原因
     * @return 是否成功更新
     */
    boolean reschedule(String messageId, String leaseOwner, Instant failedAt, int currentAttempts,
                       MQOutboxStatus nextStatus, Instant nextAvailableAt, String lastError);

    /**
     * 仅重放尚未删除的死信。
     *
     * @param messageId   全局消息标识
     * @param availableAt 重新可用时间
     * @return 是否成功重放
     */
    boolean replay(String messageId, Instant availableAt);
}
