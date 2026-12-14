package io.ddd4j.data.mq.store.mybatis.repository;

import io.ddd4j.data.mq.store.mybatis.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.mapper.InboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.model.InboxRecord;
import io.ddd4j.data.mq.store.mybatis.query.InboxRecordQuery;
import io.ddd4j.data.mybatis.repository.MybatisAggregateRepository;

/**
 * MyBatis 在消费事务内登记去重记录。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisInboxRecordRepository
        extends MybatisAggregateRepository<InboxRecordMapper, InboxRecord, InboxRecordEntity, InboxRecordQuery, Long>, InboxRecordOperations {
}
