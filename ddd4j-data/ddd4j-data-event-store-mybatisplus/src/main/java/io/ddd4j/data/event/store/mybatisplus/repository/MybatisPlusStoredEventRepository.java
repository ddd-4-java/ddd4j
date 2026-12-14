package io.ddd4j.data.event.store.mybatisplus.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.event.store.mybatis.entity.StoredEventEntity;
import io.ddd4j.data.event.store.mybatis.model.StoredEventRecord;
import io.ddd4j.data.event.store.mybatis.query.StoredEventQuery;
import io.ddd4j.data.event.store.mybatis.repository.StoredEventOperations;
import io.ddd4j.data.mybatisplus.repository.MybatisAggregateRepository;

/**
 * MyBatis-Plus 按流版本追加和读取事件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisPlusStoredEventRepository
        extends MybatisAggregateRepository<BaseMapper<StoredEventEntity>, StoredEventRecord, StoredEventEntity, StoredEventQuery, Long>, StoredEventOperations {
}
