package io.ddd4j.data.event.store.r2dbc.repository.impl;

import cn.hutool.core.io.resource.ResourceUtil;
import io.ddd4j.core.constant.EventStoreConstants;
import io.ddd4j.data.event.store.r2dbc.entity.StoredEventEntity;
import io.ddd4j.data.event.store.r2dbc.model.StoredEventRecord;
import io.ddd4j.data.event.store.r2dbc.query.StoredEventQuery;
import io.ddd4j.data.event.store.r2dbc.repository.R2dbcStoredEventRepository;
import io.ddd4j.data.r2dbc.repository.R2dbcStatements;
import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Statement;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

/**
 * 无状态的 R2DBC 事件仓储。查询按租户过滤，全局位置由整张表分配。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcStoredEventRepositoryImpl
        extends BaseRepositoryImpl<StoredEventRecord, StoredEventEntity, StoredEventQuery, Long>
        implements R2dbcStoredEventRepository {

    /**
     * 首次使用时创建事件表的数据库语句。
     */
    private static final String CREATE_TABLE_SQL =
            ResourceUtil.readUtf8Str("io/ddd4j/schema/event-store/standard/create_event_store.sql");
    /**
     * 保留原有事件列的绑定顺序，末尾绑定租户、雪花标识和创建时间。
     */
    private static final String INSERT_SQL =
            "INSERT INTO " + EventStoreConstants.TABLE_NAME
                    + " (aggregate_id, aggregate_type, version, position, event_type, event_id, correlation_id, "
                    + "causation_id, payload, timestamp, tenant_id, id, created_time, created_by, updated_by, deleted)"
                    + " VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, 0, 0, 0)";
    /**
     * 通过聚合类型、聚合标识和租户限定单条事件流的条件。
     */
    private static final String STREAM = " WHERE aggregate_type = $1 AND aggregate_id = $2 AND tenant_id = $3";
    /**
     * 读取指定租户聚合流当前版本的语句。
     */
    private static final String CURRENT_VERSION_SQL = "SELECT COUNT(*) FROM " + EventStoreConstants.TABLE_NAME + STREAM;
    /**
     * 全局位置由所有租户共享，不能附加租户过滤。
     */
    private static final String NEXT_POSITION_SQL =
            "SELECT COALESCE(MAX(position), 0) + 1 FROM " + EventStoreConstants.TABLE_NAME;
    /**
     * 按版本范围读取聚合历史的语句。
     */
    private static final String READ_RANGE_SQL = "SELECT * FROM " + EventStoreConstants.TABLE_NAME + STREAM
            + " AND version >= $4 AND version <= $5 ORDER BY version ASC";
    /**
     * 按全局位置读取事件批次的语句。
     */
    private static final String READ_ALL_SQL = "SELECT * FROM " + EventStoreConstants.TABLE_NAME
            + " WHERE position >= $1 AND tenant_id = $2 ORDER BY position ASC LIMIT $3";
    /**
     * 仅绑定专用存储协议，连接由调用方按操作传入。
     */
    public R2dbcStoredEventRepositoryImpl() {
        super(Scope.STORAGE);
    }

    @Override
    public Mono<Void> initialize(Connection connection) {
        return R2dbcStatements.execute(connection, CREATE_TABLE_SQL, statement -> statement).then();
    }

    @Override
    public Mono<Long> count(Connection connection, String tenant, String aggregateType, String aggregateId) {
        return Mono.from(connection.createStatement(CURRENT_VERSION_SQL)
                        .bind(0, aggregateType).bind(1, aggregateId).bind(2, tenant).execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class))))
                .defaultIfEmpty(0L);
    }

    @Override
    public Mono<Long> nextPosition(Connection connection) {
        return Mono.from(connection.createStatement(NEXT_POSITION_SQL).execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class))))
                .defaultIfEmpty(1L);
    }

    @Override
    public Mono<Void> insertData(Connection connection, StoredEventEntity row) {
        return super.insertData(connection, INSERT_SQL, statement -> {
            statement.bind(0, row.getAggregateId()).bind(1, row.getAggregateType())
                    .bind(2, row.getVersion()).bind(3, row.getPosition())
                    .bind(4, row.getEventType()).bind(5, row.getEventId());
            R2dbcStatements.bindNullable(statement, 6, row.getCorrelationId(), String.class);
            R2dbcStatements.bindNullable(statement, 7, row.getCausationId(), String.class);
            return statement.bind(8, row.getPayload()).bind(9, row.getTimestamp())
                    .bind(10, row.getTenantId()).bind(11, row.getId()).bind(12, row.getCreatedTime());
        }).then();
    }

    @Override
    public Flux<StoredEventEntity> findList(Connection connection, String tenant, String aggregateType,
                                            String aggregateId, long fromVersion, long toVersion) {
        return select(connection.createStatement(READ_RANGE_SQL)
                .bind(0, aggregateType).bind(1, aggregateId).bind(2, tenant)
                .bind(3, fromVersion).bind(4, toVersion));
    }

    @Override
    public Flux<StoredEventEntity> findFromPosition(Connection connection, String tenant, long fromPosition, int limit) {
        return select(connection.createStatement(READ_ALL_SQL)
                .bind(0, fromPosition).bind(1, tenant).bind(2, limit));
    }

    /**
     * 在驱动回调内复制数据，不把驱动行对象传给异步下游。
     *
     * @param statement 已绑定租户和范围的查询语句
     * @return 依照数据库返回顺序产生的事件行
     */
    private Flux<StoredEventEntity> select(Statement statement) {
        return Flux.from(statement.execute()).concatMap(result -> result.map((row, metadata) -> {
            StoredEventEntity entity = new StoredEventEntity();
            entity.setId(row.get("id", Long.class));
            entity.setTenantId(row.get("tenant_id", String.class));
            entity.setAggregateId(row.get(EventStoreConstants.COLUMN_AGGREGATE_ID, String.class));
            entity.setAggregateType(row.get(EventStoreConstants.COLUMN_AGGREGATE_TYPE, String.class));
            entity.setVersion(row.get(EventStoreConstants.COLUMN_VERSION, Long.class));
            entity.setPosition(row.get(EventStoreConstants.COLUMN_POSITION, Long.class));
            entity.setEventType(row.get(EventStoreConstants.COLUMN_EVENT_TYPE, String.class));
            entity.setPayload(row.get(EventStoreConstants.COLUMN_PAYLOAD, String.class));
            entity.setEventId(row.get(EventStoreConstants.COLUMN_EVENT_ID, String.class));
            entity.setTimestamp(row.get(EventStoreConstants.COLUMN_TIMESTAMP, LocalDateTime.class));
            entity.setCorrelationId(row.get(EventStoreConstants.COLUMN_CORRELATION_ID, String.class));
            entity.setCausationId(row.get(EventStoreConstants.COLUMN_CAUSATION_ID, String.class));
            return entity;
        }));
    }
}
