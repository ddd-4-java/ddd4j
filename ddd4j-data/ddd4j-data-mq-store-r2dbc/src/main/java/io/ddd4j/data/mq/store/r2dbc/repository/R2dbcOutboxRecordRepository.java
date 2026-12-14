package io.ddd4j.data.mq.store.r2dbc.repository;

import io.ddd4j.data.mq.store.r2dbc.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.r2dbc.model.OutboxRecord;
import io.ddd4j.data.mq.store.r2dbc.query.OutboxRecordQuery;
import io.ddd4j.data.r2dbc.repository.R2dbcAggregateRepository;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

/**
 * 响应式发件箱的行操作。追加使用业务连接，领取、确认和重排使用入口传入的独立连接。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface R2dbcOutboxRecordRepository
        extends R2dbcAggregateRepository<OutboxRecord, OutboxRecordEntity, OutboxRecordQuery, Long> {

    /**
     * 在业务事务中追加待发记录。
     *
     * @param connection 当前事务连接
     * @param record     待发消息
     * @return 写入完成信号
     */
    Mono<Void> insertData(Connection connection, MQOutboxRecord record);

    /**
     * 限量领取可派发记录，跳过被其他派发器抢先领取的行。
     *
     * @param connection 当前事务连接
     * @param leaseOwner 本次领取的持有者
     * @param now        领取时间
     * @param leaseUntil 租约到期时间
     * @param limit      数量上限
     * @return 本事务确实取得租约的记录
     */
    Mono<List<MQOutboxRecord>> claim(Connection connection, String leaseOwner, Instant now,
                                     Instant leaseUntil, int limit);

    /**
     * 确认仍由当前持有者领取的消息。
     *
     * @param connection  当前事务连接
     * @param messageId   全局消息标识
     * @param leaseOwner  租约持有者
     * @param publishedAt 确认时间
     * @return 是否成功更新
     */
    Mono<Boolean> markPublished(Connection connection, String messageId, String leaseOwner, Instant publishedAt);

    /**
     * 查询当前有效租约的尝试次数。
     *
     * @param connection 当前事务连接
     * @param messageId  全局消息标识
     * @param leaseOwner 租约持有者
     * @param failedAt   失败时间
     * @return 失去租约时为空
     */
    Mono<Integer> currentAttempts(Connection connection, String messageId, String leaseOwner, Instant failedAt);

    /**
     * 按原租约和尝试次数条件更新，避免覆盖新一轮领取。
     *
     * @param connection      当前事务连接
     * @param messageId       全局消息标识
     * @param leaseOwner      租约持有者
     * @param failedAt        失败时间
     * @param currentAttempts 决策时的尝试次数
     * @param nextStatus      重新待发或死信
     * @param nextAvailableAt 下次允许投递的时间
     * @param lastError       最近失败原因
     * @return 是否成功更新
     */
    Mono<Boolean> reschedule(Connection connection, String messageId, String leaseOwner, Instant failedAt,
                             int currentAttempts, MQOutboxStatus nextStatus, Instant nextAvailableAt, String lastError);

    /**
     * 仅重放尚未删除的死信。
     *
     * @param connection  当前事务连接
     * @param messageId   全局消息标识
     * @param availableAt 重新可用时间
     * @return 是否成功重放
     */
    Mono<Boolean> replay(Connection connection, String messageId, Instant availableAt);
}
