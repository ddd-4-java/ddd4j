package io.ddd4j.data.mq.store.mybatisplus.repository.impl;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.mq.store.mybatis.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.mapper.InboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.model.InboxRecord;
import io.ddd4j.data.mq.store.mybatis.query.InboxRecordQuery;
import io.ddd4j.data.mq.store.mybatis.repository.InboxRecordOperations;
import io.ddd4j.data.mq.store.mybatisplus.repository.MybatisPlusInboxRecordRepository;
import io.ddd4j.data.mybatis.transaction.MybatisTransactions;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;

import java.time.Instant;
import java.util.Objects;

/**
 * 在 Mapper 使用的同一连接创建保存点。重复键回退到保存点，保留之前的消费业务写入。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusInboxRecordRepositoryImpl
        extends BaseRepositoryImpl<BaseMapper<InboxRecordEntity>, InboxRecord, InboxRecordEntity, InboxRecordQuery, Long>
        implements MybatisPlusInboxRecordRepository {

    /**
     * 消费者持有的会话。
     */
    private final MybatisTransactions<InboxRecordMapper> transactions;

    /**
     * 绑定消费事务，不持有跨事务的数据库连接。
     *
     * @param transactions 绑定消费会话的 Mapper 执行器
     */
    public MybatisPlusInboxRecordRepositoryImpl(MybatisTransactions<InboxRecordMapper> transactions) {
        super(Scope.STORAGE);
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    @Override
    public boolean insertIfAbsent(String consumerId, String messageId, Instant processedAt, String tenantId) {
        InboxRecordEntity row = new InboxRecordEntity();
        row.setConsumerId(consumerId);
        row.setMessageId(messageId);
        row.setProcessedAt(processedAt);
        row.setTenantId(tenantId);
        return InboxRecordOperations.withSavepoint(transactions.transactionConnection(), () -> {
            InboxRecordMapper mapper = transactions.transactionMapper();
            return super.insertImmediate(row, entity -> mapper.receive(entity.getConsumerId(),
                    entity.getMessageId(), entity.getProcessedAt(), entity.getTenantId()));
        });
    }
}
