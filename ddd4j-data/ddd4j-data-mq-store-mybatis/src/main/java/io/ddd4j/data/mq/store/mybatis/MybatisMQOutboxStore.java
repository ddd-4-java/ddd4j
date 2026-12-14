package io.ddd4j.data.mq.store.mybatis;

import io.ddd4j.data.mq.store.mybatis.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.mapper.OutboxRecordEntityMapper;
import io.ddd4j.data.mq.store.mybatis.mapper.OutboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.repository.OutboxRecordOperations;
import io.ddd4j.data.mq.store.mybatis.repository.impl.MybatisOutboxRecordRepositoryImpl;
import io.ddd4j.data.mybatis.transaction.MybatisTransactions;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.delivery.MQOutboxStore;
import org.apache.ibatis.session.SqlSession;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * 业务会话追加，派发在同一数据源的独立 MyBatis 会话中完成。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MybatisMQOutboxStore implements MQOutboxStore {

    /**
     * 按当前业务或派发会话创建仓储，不缓存不同事务的 Mapper。
     */
    private final Function<OutboxRecordMapper, OutboxRecordOperations> repositories;


    /**
     * 业务写入使用调用方的事务。
     */
    private final MybatisTransactions<OutboxRecordMapper> transactions;

    /**
     * 在同一数据源上开启独立派发事务。
     */
    private final MybatisTransactions<OutboxRecordMapper> dispatch;

    /**
     * 绑定用于登记发件箱消息的持久化组件。
     *
     * @param session 业务事务的 MyBatis 会话或宿主提供的会话代理
     */
    public MybatisMQOutboxStore(SqlSession session) {
        this(session, MybatisOutboxRecordRepositoryImpl::new);
    }

    /**
     * 不改变会话所有权，仅选择当前框架的记录仓储。
     *
     * @param session      业务事务的原始会话
     * @param repositories 当前框架的仓储构造器
     */
    protected MybatisMQOutboxStore(SqlSession session,
                                   Function<OutboxRecordMapper, OutboxRecordOperations> repositories) {
        this.repositories = Objects.requireNonNull(repositories, "repositories");
        this.transactions = new MybatisTransactions<>(session, OutboxRecordMapper.class);
        this.dispatch = transactions.forDispatch();
    }

    /**
     * 校验租约操作所需的消息标识、持有者和时间。
     *
     * @param messageId 全局消息标识
     * @param owner     当前租约持有者
     * @param time      校验租约使用的时间
     */
    private static void requireLease(String messageId, String owner, Instant time) {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(owner, "leaseOwner");
        Objects.requireNonNull(time, "lease time");
    }

    /**
     * 将待发消息随当前业务会话一起写入。
     *
     * @param record 待写入或投递的消息
     */
    @Override
    public void append(MQOutboxRecord record) {
        Objects.requireNonNull(record, "record");
        OutboxRecordOperations repository = repositories.apply(transactions.transactionMapper());
        repository.insertData(OutboxRecordEntityMapper.toEntity(record));
    }

    /**
     * 在短事务中竞争待发送或已过期消息的租约。
     *
     * @param leaseOwner 本次派发的租约持有者
     * @param now        本轮操作的时间基准
     * @param limit      本轮操作的记录数上限
     * @param policy     决定租约时长和重试上限的投递策略
     * @return 本轮实际领取的记录
     */
    @Override
    public List<MQOutboxRecord> claim(String leaseOwner, Instant now, int limit, MQDeliveryPolicy policy) {
        if (StrKit.isBlank(leaseOwner)) {
            throw new IllegalArgumentException("leaseOwner must not be blank");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be greater than zero");
        }
        Objects.requireNonNull(now, "now must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        return independent(repository -> {
            List<OutboxRecordEntity> rows = repository.claim(leaseOwner, now, now.plus(policy.leaseDuration()), limit);
            // 在派发事务提交前解码，损坏的消息头必须让整批领取回滚。
            List<MQOutboxRecord> claimed = new ArrayList<>(rows.size());
            for (OutboxRecordEntity row : rows) {
                claimed.add(OutboxRecordEntityMapper.toRecord(row));
            }
            return claimed;
        });
    }

    /**
     * 仅对仍由当前执行者持有的有效租约登记发布确认。
     *
     * @param messageId   全局消息标识
     * @param leaseOwner  本次派发的租约持有者
     * @param publishedAt 代理确认接收消息的时间
     * @return 发布状态写入成功时为 {@code true}
     */
    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        requireLease(messageId, leaseOwner, publishedAt);
        return independent(repository -> repository.markPublished(messageId, leaseOwner, publishedAt));
    }

    /**
     * 在租约有效期内按失败次数安排重试或转入死信。
     *
     * @param messageId  全局消息标识
     * @param leaseOwner 本次派发的租约持有者
     * @param failedAt   本次投递失败的时间
     * @param lastError  最近一次投递失败的原因
     * @param policy     决定租约时长和重试上限的投递策略
     * @return 成功变更投递状态时为 {@code true}
     */
    @Override
    public boolean reschedule(String messageId, String leaseOwner, Instant failedAt, String lastError,
                              MQDeliveryPolicy policy) {
        requireLease(messageId, leaseOwner, failedAt);
        Objects.requireNonNull(policy, "policy");
        return independent(repository -> {
            OptionalInt current = repository.currentAttempts(messageId, leaseOwner, failedAt);
            if (!current.isPresent()) {
                return false;
            }
            int attempts = current.getAsInt();
            MQOutboxStatus status = policy.exhausted(attempts) ? MQOutboxStatus.DEAD : MQOutboxStatus.PENDING;
            Instant next = policy.nextAvailableAt(attempts, failedAt, ThreadLocalRandom.current().nextDouble());
            return repository.reschedule(messageId, leaseOwner, failedAt, status, next, lastError);
        });
    }

    /**
     * 将死信恢复为待发状态并重置投递进度。
     *
     * @param messageId   全局消息标识
     * @param availableAt 消息下一次可领取的时间
     * @return 成功重置死信时为 {@code true}
     */
    @Override
    public boolean replay(String messageId, Instant availableAt) {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(availableAt, "availableAt");
        return independent(repository -> repository.replay(messageId, availableAt));
    }

    /**
     * 在一个独立短事务内完成整次派发操作，事务结束后不再持有该会话的 Mapper。
     *
     * @param action 使用当前派发仓储完成的操作
     * @param <T>    操作结果类型
     * @return 成功提交的操作结果
     */
    private <T> T independent(Function<OutboxRecordOperations, T> action) {
        return dispatch.execute(mapper -> action.apply(repositories.apply(mapper)));
    }
}
