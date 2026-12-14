package io.ddd4j.data.mq.store.r2dbc.repository.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.data.mq.store.r2dbc.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.r2dbc.mapper.OutboxRecordMapper;
import io.ddd4j.data.mq.store.r2dbc.model.OutboxRecord;
import io.ddd4j.data.mq.store.r2dbc.query.OutboxRecordQuery;
import io.ddd4j.data.mq.store.r2dbc.repository.R2dbcOutboxRecordRepository;
import io.ddd4j.data.r2dbc.repository.R2dbcStatements;
import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 按消息状态、租约和尝试次数执行条件写入，不持有跨订阅的 Connection。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcOutboxRecordRepositoryImpl
        extends BaseRepositoryImpl<OutboxRecord, OutboxRecordEntity, OutboxRecordQuery, Long>
        implements R2dbcOutboxRecordRepository {

    /**
     * 读取发件箱快照所需的列清单。
     */
    private static final String SELECT_COLUMNS = "msg_id, destination, message_body, message_headers, status, "
            + "next_retry_time, lease_owner, lease_expire_time, attempt_count, error_msg, published_time";

    /**
     * 将消息头与数据库行转换成投递快照。
     */
    private final OutboxRecordMapper mapper;

    /**
     * 使用业务方提供的 JSON 配置。
     *
     * @param objectMapper 消息头序列化器
     */
    public R2dbcOutboxRecordRepositoryImpl(ObjectMapper objectMapper) {
        super(Scope.STORAGE);
        this.mapper = new OutboxRecordMapper(objectMapper);
    }

    @Override
    public Mono<Void> insertData(Connection connection, MQOutboxRecord record) {
        return super.insertData(connection, "insert into ddd4j_mq_outbox (msg_id, destination, message_body, message_headers, "
                + "status, next_retry_time, lease_owner, lease_expire_time, attempt_count, error_msg, published_time, tenant_id) "
                + "values ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12)", statement -> {
            OutboxRecordEntity row = mapper.toEntity(record);
            statement.bind(0, row.getMessageId())
                    .bind(1, row.getDestination())
                    .bind(2, row.getPayload())
                    .bind(3, row.getHeaders())
                    .bind(4, row.getStatus())
                    .bind(5, row.getAvailableAt().atOffset(ZoneOffset.UTC))
                    .bind(8, row.getAttempts());
            R2dbcStatements.bindNullable(statement, 6, row.getLeaseOwner(), String.class);
            R2dbcStatements.bindNullable(statement, 7, row.getLeaseUntil(), OffsetDateTime.class);
            R2dbcStatements.bindNullable(statement, 9, row.getLastError(), String.class);
            R2dbcStatements.bindNullable(statement, 10, row.getPublishedAt(), OffsetDateTime.class);
            R2dbcStatements.bindNullable(statement, 11, row.getTenantId(), String.class);
            return statement;
        }).then();
    }

    @Override
    public Mono<List<MQOutboxRecord>> claim(Connection connection, String leaseOwner, Instant now,
                                            Instant leaseUntil, int limit) {
        return candidateIds(connection, now, limit).flatMap(ids -> Flux.fromIterable(ids)
                .concatMap(messageId -> claimOne(connection, messageId, leaseOwner, now, leaseUntil))
                .collectList());
    }

    @Override
    public Mono<Boolean> markPublished(Connection connection, String messageId, String leaseOwner, Instant publishedAt) {
        return R2dbcStatements.execute(connection,
                        "update ddd4j_mq_outbox set status=$1, published_time=$2, updated_time=CURRENT_TIMESTAMP(3) where msg_id=$3 "
                                + "and deleted=0 and lease_owner=$4 and status=$5 and lease_expire_time>=$2", statement -> statement
                                .bind(0, MQOutboxStatus.PUBLISHED.code())
                                .bind(1, publishedAt.atOffset(ZoneOffset.UTC))
                                .bind(2, messageId)
                                .bind(3, leaseOwner)
                                .bind(4, MQOutboxStatus.LEASED.code()))
                .map(updated -> updated == 1L);
    }

    @Override
    public Mono<Boolean> replay(Connection connection, String messageId, Instant availableAt) {
        return R2dbcStatements.execute(connection,
                        "update ddd4j_mq_outbox set status=$1, next_retry_time=$2, lease_owner=null, lease_expire_time=null, "
                                + "attempt_count=0, error_msg=null, published_time=null, updated_time=CURRENT_TIMESTAMP(3) where msg_id=$3 and deleted=0 and status=$4",
                        statement -> statement.bind(0, MQOutboxStatus.PENDING.code())
                                .bind(1, availableAt.atOffset(ZoneOffset.UTC))
                                .bind(2, messageId)
                                .bind(3, MQOutboxStatus.DEAD.code()))
                .map(updated -> updated == 1L);
    }

    @Override
    public Mono<Boolean> reschedule(Connection connection, String messageId, String leaseOwner, Instant failedAt,
                                    int attempts, MQOutboxStatus nextStatus, Instant nextAvailableAt, String lastError) {
        return R2dbcStatements.execute(connection, """
                update ddd4j_mq_outbox
                set status=$1, next_retry_time=$2, lease_owner=null, lease_expire_time=null, error_msg=$3,
                    updated_time=CURRENT_TIMESTAMP(3)
                where msg_id=$4 and deleted=0 and lease_owner=$5 and status=$6
                  and lease_expire_time>=$7 and attempt_count=$8
                """, statement -> {
            statement.bind(0, nextStatus.code())
                    .bind(1, nextAvailableAt.atOffset(ZoneOffset.UTC))
                    .bind(3, messageId)
                    .bind(4, leaseOwner)
                    .bind(5, MQOutboxStatus.LEASED.code())
                    .bind(6, failedAt.atOffset(ZoneOffset.UTC))
                    .bind(7, attempts);
            R2dbcStatements.bindNullable(statement, 2, lastError, String.class);
            return statement;
        }).map(updated -> updated == 1L);
    }

    /**
     * 按本轮领取上限筛选可尝试领取的消息。
     *
     * @param connection 本次操作使用的数据库连接
     * @param now        当前操作的时间基准
     * @param limit      本次最多读取的记录数
     * @return 尚需逐条竞争租约的候选消息标识
     */
    private Mono<List<String>> candidateIds(Connection connection, Instant now, int limit) {
        return Flux.from(connection.createStatement("select msg_id from ddd4j_mq_outbox "
                                + "where deleted=0 and next_retry_time<=$1 and (status=$2 or (status=$3 and lease_expire_time<$1)) "
                                + "order by next_retry_time, msg_id limit $4")
                        .bind(0, now.atOffset(ZoneOffset.UTC))
                        .bind(1, MQOutboxStatus.PENDING.code())
                        .bind(2, MQOutboxStatus.LEASED.code())
                        .bind(3, limit)
                        .execute())
                .flatMap(result -> result.map((row, metadata) -> row.get(0, String.class)))
                .collectList();
    }

    /**
     * 以条件更新竞争单条消息的投递租约。
     *
     * @param connection 本次操作使用的数据库连接
     * @param messageId  全局消息标识
     * @param leaseOwner 本轮派发的租约持有者
     * @param now        当前操作的时间基准
     * @param leaseUntil 本次投递的租约到期时间
     * @return 领取成功时发出消息，未取得租约时为空
     */
    private Mono<MQOutboxRecord> claimOne(Connection connection, String messageId, String leaseOwner,
                                          Instant now, Instant leaseUntil) {
        return R2dbcStatements.execute(connection, """
                                update ddd4j_mq_outbox
                                set status=$1, lease_owner=$2, lease_expire_time=$3, attempt_count=attempt_count+1,
                                    updated_time=CURRENT_TIMESTAMP(3)
                                where msg_id=$4 and deleted=0 and next_retry_time<=$7
                                  and (status=$5 or (status=$6 and lease_expire_time<$7))
                                """,
                        statement -> statement.bind(0, MQOutboxStatus.LEASED.code())
                                .bind(1, leaseOwner)
                                .bind(2, leaseUntil.atOffset(ZoneOffset.UTC))
                                .bind(3, messageId)
                                .bind(4, MQOutboxStatus.PENDING.code())
                                .bind(5, MQOutboxStatus.LEASED.code())
                                .bind(6, now.atOffset(ZoneOffset.UTC)))
                .flatMap(updated -> updated == 1L ? find(connection, messageId) : Mono.empty());
    }

    /**
     * 按消息标识和有效租约读取尝试次数。
     *
     * @param connection 本次操作使用的数据库连接
     * @param messageId  全局消息标识
     * @param leaseOwner 本轮派发的租约持有者
     * @param now        当前操作的时间基准
     * @return 与当前租约匹配的尝试次数
     */
    @Override
    public Mono<Integer> currentAttempts(Connection connection, String messageId, String leaseOwner, Instant now) {
        return Mono.from(connection.createStatement("select attempt_count from ddd4j_mq_outbox where msg_id=$1 "
                                + "and deleted=0 and lease_owner=$2 and status=$3 and lease_expire_time>=$4")
                        .bind(0, messageId)
                        .bind(1, leaseOwner)
                        .bind(2, MQOutboxStatus.LEASED.code())
                        .bind(3, now.atOffset(ZoneOffset.UTC))
                        .execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Integer.class))));
    }

    /**
     * 按全局消息标识回读发件箱记录。
     *
     * @param connection 本次操作使用的数据库连接
     * @param messageId  全局消息标识
     * @return 对应的消息记录，未找到时为空
     */
    private Mono<MQOutboxRecord> find(Connection connection, String messageId) {
        return Mono.from(connection.createStatement("select " + SELECT_COLUMNS
                                + " from ddd4j_mq_outbox where msg_id=$1")
                        .bind(0, messageId)
                        .execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) -> mapper.toRecord(row))));
    }
}
