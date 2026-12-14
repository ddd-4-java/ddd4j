/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.data.mq.store.r2dbc;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.data.r2dbc.repository.R2dbcStore;
import io.ddd4j.data.r2dbc.transaction.R2dbcTransactions;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.message.MessageHeaders;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.Statement;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * 以 R2DBC 条件更新实现 Outbox 的业务写入、短事务领取、确认、重试与重放。
 *
 * <p>{@link #append(Connection, MQOutboxRecord)} 使用调用方已开启事务的连接；
 * 其余方法各自使用独立短事务，不在业务事务内等待 Broker。生产代码不使用 {@code block()}。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcMQOutboxStore extends R2dbcStore {

    /**
     * 读取发件箱快照所需的列清单。
     */
    private static final String SELECT_COLUMNS = "msg_id, destination, message_body, message_headers, status, "
            + "next_retry_time, lease_owner, lease_expire_time, attempt_count, error_msg, published_time";

    /**
     * 管理独立响应式事务与连接释放的执行器。
     */
    private final R2dbcTransactions transactions;
    /**
     * 处理事件或消息头 JSON 的映射器。
     */
    private final ObjectMapper objectMapper;

    /**
     * 使用默认 JSON 模块发现机制创建存储。
     *
     * @param connectionFactory R2DBC 连接工厂
     */
    public R2dbcMQOutboxStore(ConnectionFactory connectionFactory) {
        this(connectionFactory, JsonMapper.builder().findAndAddModules().build());
    }

    /**
     * 创建 R2DBC Outbox 存储。
     *
     * @param connectionFactory R2DBC 连接工厂
     * @param objectMapper      仅用于消息头 JSON 的序列化器
     */
    public R2dbcMQOutboxStore(ConnectionFactory connectionFactory, ObjectMapper objectMapper) {
        this.transactions = new R2dbcTransactions(Objects.requireNonNull(connectionFactory, "connectionFactory must not be null"));
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * 绑定参数并执行一条更新语句。
     *
     * @param connection 本次操作使用的数据库连接
     * @param sql        要执行的参数化语句
     * @param binder     负责绑定语句参数的回调
     * @return 数据库报告的影响行数
     */
    private static Mono<Long> execute(Connection connection, String sql, UnaryOperator<Statement> binder) {
        return Mono.from(binder.apply(connection.createStatement(sql)).execute())
                .flatMap(result -> Mono.from(result.getRowsUpdated()));
    }

    /**
     * 在调用方业务事务中追加待投递记录。
     *
     * @param connection 已开启业务事务的连接，调用方负责提交或回滚
     * @param record     待投递记录
     * @return 写入完成信号，不表示业务事务已提交
     */
    public Mono<Void> append(Connection connection, MQOutboxRecord record) {
        Objects.requireNonNull(connection, "connection must not be null");
        Objects.requireNonNull(record, "record must not be null");
        return Mono.defer(() -> {
            requireTransaction(connection, "append requires an active business transaction");
            return execute(connection, "insert into ddd4j_mq_outbox (msg_id, destination, message_body, message_headers, "
                    + "status, next_retry_time, lease_owner, lease_expire_time, attempt_count, error_msg, published_time, tenant_id) "
                    + "values ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12)", statement -> {
                statement.bind(0, record.messageId())
                        .bind(1, record.destination())
                        .bind(2, record.payload())
                        .bind(3, writeHeaders(record.headers()))
                        .bind(4, record.status().code())
                        .bind(5, record.availableAt().atOffset(java.time.ZoneOffset.UTC))
                        .bind(8, record.attempts());
                bindNullable(statement, 6, record.leaseOwner(), String.class);
                bindNullable(statement, 7, record.leaseUntil(), OffsetDateTime.class);
                bindNullable(statement, 9, record.lastError(), String.class);
                bindNullable(statement, 10, record.publishedAt(), OffsetDateTime.class);
                bindNullable(statement, 11, record.headers().get(MessageHeaders.HEADER_TENANT_ID), String.class);
                return statement;
            }).then();
        });
    }

    /**
     * 在独立短事务内领取待投递或租约已过期的记录。
     *
     * @param leaseOwner 当前投递实例标识
     * @param now        当前时间
     * @param limit      最多领取数量
     * @param policy     租约与重试策略
     * @return 当前实例实际取得租约的记录，attempts 已加一
     */
    public Flux<MQOutboxRecord> claim(String leaseOwner, Instant now, int limit, MQDeliveryPolicy policy) {
        if (StrKit.isBlank(leaseOwner)) {
            throw new IllegalArgumentException("leaseOwner must not be blank");
        }
        Objects.requireNonNull(now, "now must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be greater than zero");
        }
        return Flux.defer(() -> transactions.executeIndependent("claim", connection ->
                candidateIds(connection, now, limit).flatMap(ids ->
                        Flux.fromIterable(ids)
                                .concatMap(messageId -> claimOne(connection, messageId, leaseOwner, now, policy))
                                .collectList())).flatMapMany(Flux::fromIterable));
    }

    /**
     * 仅由未过期租约持有者确认 Broker 已接收。
     *
     * @param messageId   稳定消息标识
     * @param leaseOwner  当前租约持有者
     * @param publishedAt Broker 确认时间
     * @return 是否完成条件更新；旧 owner 返回 false
     */
    public Mono<Boolean> markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(leaseOwner, "leaseOwner must not be null");
        Objects.requireNonNull(publishedAt, "publishedAt must not be null");
        return transactions.executeIndependent("markPublished", connection -> execute(connection,
                "update ddd4j_mq_outbox set status=$1, published_time=$2, updated_time=CURRENT_TIMESTAMP(3) where msg_id=$3 "
                        + "and deleted=0 and lease_owner=$4 and status=$5 and lease_expire_time>=$2", statement -> statement
                        .bind(0, MQOutboxStatus.PUBLISHED.code())
                        .bind(1, publishedAt.atOffset(java.time.ZoneOffset.UTC))
                        .bind(2, messageId)
                        .bind(3, leaseOwner)
                        .bind(4, MQOutboxStatus.LEASED.code()))
                .map(updated -> updated == 1L));
    }

    /**
     * 仅由未过期租约持有者登记重试或死信。
     *
     * @param messageId  稳定消息标识
     * @param leaseOwner 当前租约持有者
     * @param failedAt   失败时间
     * @param lastError  可诊断失败原因
     * @param policy     重试与死信策略
     * @return 是否完成条件更新；旧 owner 返回 false
     */
    public Mono<Boolean> reschedule(String messageId, String leaseOwner, Instant failedAt, String lastError,
                                    MQDeliveryPolicy policy) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(leaseOwner, "leaseOwner must not be null");
        Objects.requireNonNull(failedAt, "failedAt must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        return transactions.executeIndependent("reschedule", connection -> currentAttempts(connection, messageId, leaseOwner, failedAt)
                .flatMap(attempts -> {
                    MQOutboxStatus nextStatus = policy.exhausted(attempts)
                            ? MQOutboxStatus.DEAD : MQOutboxStatus.PENDING;
                    Instant nextAvailableAt = policy.nextAvailableAt(attempts, failedAt, Math.random());
                    return execute(connection, """
                            update ddd4j_mq_outbox
                            set status=$1, next_retry_time=$2, lease_owner=null, lease_expire_time=null, error_msg=$3,
                                updated_time=CURRENT_TIMESTAMP(3)
                            where msg_id=$4 and deleted=0 and lease_owner=$5 and status=$6
                              and lease_expire_time>=$7 and attempt_count=$8
                            """, statement -> {
                        statement.bind(0, nextStatus.code())
                                .bind(1, nextAvailableAt.atOffset(java.time.ZoneOffset.UTC))
                                .bind(3, messageId)
                                .bind(4, leaseOwner)
                                .bind(5, MQOutboxStatus.LEASED.code())
                                .bind(6, failedAt.atOffset(java.time.ZoneOffset.UTC))
                                .bind(7, attempts);
                        bindNullable(statement, 2, lastError, String.class);
                        return statement;
                    }).map(updated -> updated == 1L);
                })
                .defaultIfEmpty(false));
    }

    /**
     * 将死信重置为待投递，并清空旧租约、错误和尝试次数。
     *
     * @param messageId   稳定消息标识
     * @param availableAt 重放后的可投递时间
     * @return 是否重放了死信记录
     */
    public Mono<Boolean> replay(String messageId, Instant availableAt) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(availableAt, "availableAt must not be null");
        return transactions.executeIndependent("replay", connection -> execute(connection,
                "update ddd4j_mq_outbox set status=$1, next_retry_time=$2, lease_owner=null, lease_expire_time=null, "
                        + "attempt_count=0, error_msg=null, published_time=null, updated_time=CURRENT_TIMESTAMP(3) where msg_id=$3 and deleted=0 and status=$4",
                statement -> statement.bind(0, MQOutboxStatus.PENDING.code())
                        .bind(1, availableAt.atOffset(java.time.ZoneOffset.UTC))
                        .bind(2, messageId)
                        .bind(3, MQOutboxStatus.DEAD.code()))
                .map(updated -> updated == 1L));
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
                        .bind(0, now.atOffset(java.time.ZoneOffset.UTC))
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
     * @param policy     本次投递使用的租约和重试策略
     * @return 领取成功时发出消息，未取得租约时为空
     */
    private Mono<MQOutboxRecord> claimOne(Connection connection, String messageId, String leaseOwner,
                                          Instant now, MQDeliveryPolicy policy) {
        Instant leaseUntil = now.plus(policy.leaseDuration());
        return execute(connection, """
                        update ddd4j_mq_outbox
                        set status=$1, lease_owner=$2, lease_expire_time=$3, attempt_count=attempt_count+1,
                            updated_time=CURRENT_TIMESTAMP(3)
                        where msg_id=$4 and deleted=0 and next_retry_time<=$7
                          and (status=$5 or (status=$6 and lease_expire_time<$7))
                        """,
                statement -> statement.bind(0, MQOutboxStatus.LEASED.code())
                        .bind(1, leaseOwner)
                        .bind(2, leaseUntil.atOffset(java.time.ZoneOffset.UTC))
                        .bind(3, messageId)
                        .bind(4, MQOutboxStatus.PENDING.code())
                        .bind(5, MQOutboxStatus.LEASED.code())
                        .bind(6, now.atOffset(java.time.ZoneOffset.UTC)))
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
    private Mono<Integer> currentAttempts(Connection connection, String messageId, String leaseOwner, Instant now) {
        return Mono.from(connection.createStatement("select attempt_count from ddd4j_mq_outbox where msg_id=$1 "
                                + "and deleted=0 and lease_owner=$2 and status=$3 and lease_expire_time>=$4")
                        .bind(0, messageId)
                        .bind(1, leaseOwner)
                        .bind(2, MQOutboxStatus.LEASED.code())
                        .bind(3, now.atOffset(java.time.ZoneOffset.UTC))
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
                .flatMap(result -> Mono.from(result.map((row, metadata) -> toRecord(row))));
    }

    /**
     * 从持久化数据恢复消息和投递状态。
     *
     * @param row 待映射的数据行
     * @return 包含消息头与租约信息的发件箱记录
     */
    private MQOutboxRecord toRecord(Row row) {
        return new MQOutboxRecord(
                row.get("msg_id", String.class),
                row.get("destination", String.class),
                row.get("message_body", String.class),
                readHeaders(row.get("message_headers", String.class)),
                MQOutboxStatus.fromCode(row.get("status", Short.class)),
                instant(row, "next_retry_time"),
                row.get("lease_owner", String.class),
                instant(row, "lease_expire_time"),
                row.get("attempt_count", Integer.class),
                row.get("error_msg", String.class),
                instant(row, "published_time"));
    }

    /**
     * 将结果行的时间列转换为时间点。
     *
     * @param row    待映射的数据行
     * @param column 持久化列名
     * @return 指定列对应的时间点
     */
    private Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return Objects.isNull(value) ? null : value.toInstant();
    }

    /**
     * 将消息头序列化到发件箱列。
     *
     * @param headers 消息头键值对
     * @return 消息头的 JSON 表示
     */
    private String writeHeaders(Map<String, String> headers) {
        try {
            return objectMapper.writeValueAsString(headers);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot serialize Outbox headers", exception);
        }
    }

    /**
     * 解析发件箱中保存的消息头。
     *
     * @param headers 消息头的 JSON 文本
     * @return 供消息发送端使用的键值对
     */
    private Map<String, String> readHeaders(String headers) {
        try {
            return objectMapper.readValue(headers,
                    objectMapper.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, String.class));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot deserialize Outbox headers", exception);
        }
    }
}
