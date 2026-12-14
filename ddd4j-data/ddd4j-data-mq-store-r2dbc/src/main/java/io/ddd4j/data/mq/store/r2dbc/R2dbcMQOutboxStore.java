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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.data.mq.store.r2dbc.repository.R2dbcOutboxRecordRepository;
import io.ddd4j.data.mq.store.r2dbc.repository.impl.R2dbcOutboxRecordRepositoryImpl;
import io.ddd4j.data.r2dbc.transaction.R2dbcTransactions;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;

/**
 * 以 R2DBC 条件更新实现 Outbox 的业务写入、短事务领取、确认、重试与重放。
 *
 * <p>{@link #append(Connection, MQOutboxRecord)} 使用调用方已开启事务的连接；
 * 其余方法各自使用独立短事务，不在业务事务内等待 Broker。生产代码不使用 {@code block()}。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcMQOutboxStore {

    /**
     * 管理独立响应式事务与连接释放的执行器。
     */
    private final R2dbcTransactions transactions;
    /**
     * 事务内的消息行读写，状态决策仍由投递策略负责。
     */
    private final R2dbcOutboxRecordRepository repository;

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
        this.repository = new R2dbcOutboxRecordRepositoryImpl(objectMapper);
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
            R2dbcTransactions.requireTransaction(connection, "append requires an active business transaction");
            return repository.insertData(connection, record);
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
                        repository.claim(connection, leaseOwner, now, now.plus(policy.leaseDuration()), limit))
                .flatMapMany(Flux::fromIterable));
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
        return transactions.executeIndependent("markPublished", connection ->
                repository.markPublished(connection, messageId, leaseOwner, publishedAt));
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
        return transactions.executeIndependent("reschedule", connection ->
                repository.currentAttempts(connection, messageId, leaseOwner, failedAt)
                        .flatMap(attempts -> {
                            MQOutboxStatus nextStatus = policy.exhausted(attempts)
                                    ? MQOutboxStatus.DEAD : MQOutboxStatus.PENDING;
                            Instant nextAvailableAt = policy.nextAvailableAt(attempts, failedAt, Math.random());
                            return repository.reschedule(connection, messageId, leaseOwner, failedAt, attempts,
                                    nextStatus, nextAvailableAt, lastError);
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
        return transactions.executeIndependent("replay", connection ->
                repository.replay(connection, messageId, availableAt));
    }
}
