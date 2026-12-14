package io.ddd4j.data.event.store.mybatisplus.repository.impl;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.data.event.store.mybatis.entity.StoredEventEntity;
import io.ddd4j.data.event.store.mybatis.mapper.EventMapper;
import io.ddd4j.data.event.store.mybatis.model.StoredEventRecord;
import io.ddd4j.data.event.store.mybatis.query.StoredEventQuery;
import io.ddd4j.data.event.store.mybatis.repository.StoredEventOperations;
import io.ddd4j.data.event.store.mybatisplus.repository.MybatisPlusStoredEventRepository;
import io.ddd4j.data.mybatis.transaction.MybatisTransactions;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;

import java.util.List;
import java.util.Objects;

/**
 * 一次批次只借用一个 Mapper。通过宿主会话追加时，由宿主决定提交或回滚。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusStoredEventRepositoryImpl
        extends BaseRepositoryImpl<BaseMapper<StoredEventEntity>, StoredEventRecord, StoredEventEntity, StoredEventQuery, Long>
        implements MybatisPlusStoredEventRepository {

    /**
     * 绑定事件 Mapper 与事务的执行器。
     */
    private final MybatisTransactions<EventMapper> transactions;
    /**
     * 写入时使用与读端相同的载荷格式。
     */
    private final EventPayloadSerializer serializer;

    /**
     * 绑定事件表的读写环境。
     *
     * @param transactions 独立或宿主管理的会话
     * @param serializer   事件载荷序列化器
     */
    public MybatisPlusStoredEventRepositoryImpl(MybatisTransactions<EventMapper> transactions,
                                                EventPayloadSerializer serializer) {
        super(Scope.STORAGE);
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.serializer = Objects.requireNonNull(serializer, "serializer");
    }

    /**
     * 在同一事务内校验流版本并按顺序追加事件。
     *
     * @param aggregateType   事件所属的聚合类型
     * @param aggregateId     事件所属的聚合标识
     * @param events          按追加顺序排列的领域事件
     * @param expectedVersion 追加前期望的流版本
     */
    @Override
    public void insertBatch(String aggregateType, String aggregateId, List<? extends DomainEvent<?>> events, long expectedVersion) {
        transactions.execute(mapper -> {
            StoredEventOperations.append(mapper, serializer, aggregateType, aggregateId, events, expectedVersion,
                    row -> super.insertData(row, mapper::insert));
            return null;
        });
    }

    @Override
    public List<StoredEventEntity> findList(String aggregateType, String aggregateId, long fromVersion, long toVersion) {
        return transactions.execute(mapper -> mapper.read(EventStoreTenant.current(), aggregateType, aggregateId,
                fromVersion, toVersion));
    }

    @Override
    public List<StoredEventEntity> findFromPosition(long fromPosition, int limit) {
        return transactions.execute(mapper -> mapper.readAll(EventStoreTenant.current(), fromPosition, limit));
    }
}
