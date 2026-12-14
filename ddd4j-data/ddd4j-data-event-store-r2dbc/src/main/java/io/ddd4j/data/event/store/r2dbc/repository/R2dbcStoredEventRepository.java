package io.ddd4j.data.event.store.r2dbc.repository;

import io.ddd4j.data.event.store.r2dbc.entity.StoredEventEntity;
import io.ddd4j.data.event.store.r2dbc.model.StoredEventRecord;
import io.ddd4j.data.event.store.r2dbc.query.StoredEventQuery;
import io.ddd4j.data.r2dbc.repository.R2dbcAggregateRepository;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 在调用方提供的连接上读写事件，仓储不提交、回滚或关闭连接。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface R2dbcStoredEventRepository
        extends R2dbcAggregateRepository<StoredEventRecord, StoredEventEntity, StoredEventQuery, Long> {

    /**
     * 使用独立连接初始化事件表。
     *
     * @param connection 建表连接
     * @return 初始化完成信号
     */
    Mono<Void> initialize(Connection connection);

    /**
     * 查询流的当前版本。
     *
     * @param connection    追加事务连接
     * @param tenant        订阅时绑定的租户
     * @param aggregateType 聚合类型
     * @param aggregateId   类型化聚合标识
     * @return 已写入的版本数
     */
    Mono<Long> count(Connection connection, String tenant, String aggregateType, String aggregateId);

    /**
     * 查询全表下一个可用位置。
     *
     * @param connection 追加事务连接
     * @return 下一全局位置
     */
    Mono<Long> nextPosition(Connection connection);

    /**
     * 写入已分配版本和全局位置的事件。
     *
     * @param connection 追加事务连接
     * @param row        待写入的事件行
     * @return 写入完成信号，提交由调用方负责
     */
    Mono<Void> insertData(Connection connection, StoredEventEntity row);

    /**
     * 读取一条流内的事件。
     *
     * @param connection    读取连接
     * @param tenant        订阅时绑定的租户
     * @param aggregateType 聚合类型
     * @param aggregateId   类型化聚合标识
     * @param fromVersion   起始版本，含
     * @param toVersion     结束版本，含
     * @return 版本升序的事件行
     */
    Flux<StoredEventEntity> findList(Connection connection, String tenant, String aggregateType,
                                     String aggregateId, long fromVersion, long toVersion);

    /**
     * 从包含起点的全局序列中读取指定租户的事件。
     *
     * @param connection   读取连接
     * @param tenant       订阅时绑定的租户
     * @param fromPosition 起始位置
     * @param limit        读取上限
     * @return 位置升序的事件行
     */
    Flux<StoredEventEntity> findFromPosition(Connection connection, String tenant, long fromPosition, int limit);
}
