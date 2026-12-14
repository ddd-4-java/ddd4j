package io.ddd4j.data.mq.store.mybatisplus.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.mq.store.mybatis.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.mybatis.model.OutboxRecord;
import io.ddd4j.data.mq.store.mybatis.query.OutboxRecordQuery;
import io.ddd4j.data.mq.store.mybatis.repository.OutboxRecordOperations;
import io.ddd4j.data.mybatisplus.repository.MybatisAggregateRepository;

/**
 * MyBatis-Plus 追加消息并按持有者与有效租约更新投递状态。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisPlusOutboxRecordRepository
        extends MybatisAggregateRepository<BaseMapper<OutboxRecordEntity>, OutboxRecord, OutboxRecordEntity, OutboxRecordQuery, Long>, OutboxRecordOperations {
}
