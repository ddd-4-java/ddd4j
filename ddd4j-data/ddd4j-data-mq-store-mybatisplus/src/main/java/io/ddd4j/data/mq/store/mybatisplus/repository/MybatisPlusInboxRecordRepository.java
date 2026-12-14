package io.ddd4j.data.mq.store.mybatisplus.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.mq.store.mybatis.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.model.InboxRecord;
import io.ddd4j.data.mq.store.mybatis.query.InboxRecordQuery;
import io.ddd4j.data.mq.store.mybatis.repository.InboxRecordOperations;
import io.ddd4j.data.mybatisplus.repository.MybatisAggregateRepository;

/**
 * MyBatis-Plus 在消费事务内登记去重记录。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisPlusInboxRecordRepository
        extends MybatisAggregateRepository<BaseMapper<InboxRecordEntity>, InboxRecord, InboxRecordEntity, InboxRecordQuery, Long>, InboxRecordOperations {
}
