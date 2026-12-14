package io.ddd4j.data.mq.store.mybatis.repository;

import io.ddd4j.data.mq.store.mybatis.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.mapper.OutboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.model.OutboxRecord;
import io.ddd4j.data.mq.store.mybatis.query.OutboxRecordQuery;
import io.ddd4j.data.mybatis.repository.MybatisAggregateRepository;

/**
 * MyBatis 追加消息并按持有者与有效租约更新投递状态。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisOutboxRecordRepository
        extends MybatisAggregateRepository<OutboxRecordMapper, OutboxRecord, OutboxRecordEntity, OutboxRecordQuery, Long>, OutboxRecordOperations {
}
