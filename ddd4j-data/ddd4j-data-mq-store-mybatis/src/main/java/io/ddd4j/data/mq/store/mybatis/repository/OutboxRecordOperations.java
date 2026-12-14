package io.ddd4j.data.mq.store.mybatis.repository;

import io.ddd4j.data.mq.store.mybatis.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.mapper.OutboxRecordMapper;
import io.ddd4j.mq.delivery.MQOutboxStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * 发件箱记录的条件写入。在同一会话内锁定租约记录、读取次数并重排。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface OutboxRecordOperations {

    /**
     * 在当前派发事务内按候选顺序逐条竞争，仅读回领取成功的消息。
     *
     * @param mapper     当前事务的发件箱映射
     * @param leaseOwner 派发器标识
     * @param now        领取时间
     * @param leaseUntil 租约截止时间
     * @param limit      领取上限
     * @return 成功取得租约的消息
     */
    static List<OutboxRecordEntity> claimBatch(OutboxRecordMapper mapper, String leaseOwner,
                                               Instant now, Instant leaseUntil, int limit) {
        List<OutboxRecordEntity> claimed = new ArrayList<>();
        for (String messageId : mapper.due(now, limit)) {
            if (mapper.claim(messageId, leaseOwner, now, leaseUntil) == 1) {
                claimed.add(mapper.load(messageId));
            }
        }
        return claimed;
    }

    /**
     * 在业务事务内写入待发记录。
     *
     * @param row 待发消息
     * @return 已写入的记录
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
     * 锁定当前有效租约的记录并查询尝试次数，调用方应在同一事务内完成重排。
     *
     * @param messageId  全局消息标识
     * @param leaseOwner 租约持有者
     * @param failedAt   失败时间
     * @return 失去租约时为空
     */
    OptionalInt currentAttempts(String messageId, String leaseOwner, Instant failedAt);

    /**
     * 在读取尝试次数的同一事务中重排，更新时再次检查租约。
     *
     * @param messageId       全局消息标识
     * @param leaseOwner      租约持有者
     * @param failedAt        失败时间
     * @param nextStatus      重新待发或死信
     * @param nextAvailableAt 下次允许投递的时间
     * @param lastError       最近失败原因
     * @return 是否成功更新
     */
    boolean reschedule(String messageId, String leaseOwner, Instant failedAt,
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
