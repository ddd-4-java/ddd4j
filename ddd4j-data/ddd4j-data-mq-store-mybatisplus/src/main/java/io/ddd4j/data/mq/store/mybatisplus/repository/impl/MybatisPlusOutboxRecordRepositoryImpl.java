package io.ddd4j.data.mq.store.mybatisplus.repository.impl;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.mq.store.mybatis.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.mapper.OutboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.model.OutboxRecord;
import io.ddd4j.data.mq.store.mybatis.query.OutboxRecordQuery;
import io.ddd4j.data.mq.store.mybatis.repository.OutboxRecordOperations;
import io.ddd4j.data.mq.store.mybatisplus.repository.MybatisPlusOutboxRecordRepository;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;
import io.ddd4j.mq.delivery.MQOutboxStatus;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * 绑定当前 MyBatis 会话，逐条竞争租约，只回读本次成功领取的消息。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusOutboxRecordRepositoryImpl
        extends BaseRepositoryImpl<BaseMapper<OutboxRecordEntity>, OutboxRecord, OutboxRecordEntity, OutboxRecordQuery, Long>
        implements MybatisPlusOutboxRecordRepository {

    /**
     * 仅在当前业务事务或派发事务内有效。
     */
    private final OutboxRecordMapper mapper;

    /**
     * 绑定当前事务的 Mapper。
     *
     * @param mapper 发件箱行映射接口
     */
    public MybatisPlusOutboxRecordRepositoryImpl(OutboxRecordMapper mapper) {
        super(Scope.STORAGE);
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public OutboxRecordEntity insertData(OutboxRecordEntity row) {
        return super.insertData(row, mapper::insertData);
    }

    @Override
    public List<OutboxRecordEntity> claim(String leaseOwner, Instant now, Instant leaseUntil, int limit) {
        return OutboxRecordOperations.claimBatch(mapper, leaseOwner, now, leaseUntil, limit);
    }

    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        return mapper.publish(messageId, leaseOwner, publishedAt) == 1;
    }

    @Override
    public OptionalInt currentAttempts(String messageId, String leaseOwner, Instant failedAt) {
        Integer attempts = mapper.attempts(messageId, leaseOwner, failedAt);
        return Objects.isNull(attempts) ? OptionalInt.empty() : OptionalInt.of(attempts);
    }

    @Override
    public boolean reschedule(String messageId, String leaseOwner, Instant failedAt,
                              MQOutboxStatus nextStatus, Instant nextAvailableAt, String lastError) {
        return mapper.retry(messageId, leaseOwner, failedAt, nextStatus.code(), nextAvailableAt, lastError) == 1;
    }

    @Override
    public boolean replay(String messageId, Instant availableAt) {
        return mapper.replay(messageId, availableAt) == 1;
    }
}
