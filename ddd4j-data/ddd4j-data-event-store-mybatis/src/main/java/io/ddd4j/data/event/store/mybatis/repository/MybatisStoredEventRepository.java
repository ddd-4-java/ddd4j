package io.ddd4j.data.event.store.mybatis.repository;

import io.ddd4j.data.event.store.mybatis.entity.StoredEventEntity;
import io.ddd4j.data.event.store.mybatis.mapper.EventMapper;
import io.ddd4j.data.event.store.mybatis.model.StoredEventRecord;
import io.ddd4j.data.event.store.mybatis.query.StoredEventQuery;
import io.ddd4j.data.mybatis.repository.MybatisAggregateRepository;

/**
 * MyBatis 按流版本追加和读取事件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisStoredEventRepository
        extends MybatisAggregateRepository<EventMapper, StoredEventRecord, StoredEventEntity, StoredEventQuery, Long>, StoredEventOperations {
}
