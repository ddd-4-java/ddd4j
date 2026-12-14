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
package io.ddd4j.data.event.store.r2dbc;

import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.eventstore.AsyncEventStore;
import io.ddd4j.core.cqrs.eventstore.AsyncStoredEvent;
import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.*;
import io.ddd4j.data.event.store.r2dbc.entity.StoredEventEntity;
import io.ddd4j.data.event.store.r2dbc.repository.R2dbcStoredEventRepository;
import io.ddd4j.data.event.store.r2dbc.repository.impl.R2dbcStoredEventRepositoryImpl;
import io.ddd4j.data.r2dbc.transaction.R2dbcTransactions;
import io.ddd4j.kit.lang.IdKit;
import io.ddd4j.kit.text.StrPool;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;

/**
 * 事件存储异步轨道实现（纯 {@code io.r2dbc.spi} 真响应式事务，ADR-0005 单轨决策）。
 *
 * <p>实现 core 的 {@link AsyncEventStore}：append 的乐观锁校验、position 分配与写入
 * 在同一事务内原子完成（{@code beginTransaction → 校验 → 写入 → commit}，失败整体回滚
 * 不留半截流）；读侧以 {@link Flux} 流式输出，{@code limit} 下推为 SQL 分页。
 *
 * <p><b>与同步轨道的关系</b></p>
 * <ul>
 *   <li>共享同一张表 {@code DDD4J_EVENT_STORE}（建表语句与同步实现一致，含
 *       {@code aggregate_type} 列）；position 全局递增，跨两轨单调不冲突</li>
 *   <li>同步 {@code R2dbcEventStore} 是本实现的阻塞适配器，两种调用方式共享
 *       {@code aggregateId.asTypedString()} 编码与同一套持久化逻辑</li>
 *   <li>读取时经 {@link EntityIdRegistry} 还原 typed id：自定义 id 类型需先
 *       {@code EntityIdRegistry.register(...)}（{@code StringEntityId} 已默认注册）；
 *       未注册类型在 {@link #readAll(long, int)} 中显式报错而非静默降级</li>
 * </ul>
 *
 * <p><b>payload</b></p>
 * <p>经 {@link EventPayloadSerializer}（Jackson 2，无多态标记的安全序列化契约——
 * 2.0.x 主线版本；3.0.x 已迁 Jackson 3，签名相同实现切换）序列化/还原；事件类缺失
 * （被删除/重命名）时以明确错误信号失败——异步轨道的
 * {@link AsyncStoredEvent#payload()} 要求类型化 {@link DomainEvent}，不做 Map 回退。
 *
 * <p><b>时间戳</b></p>
 * <p>写入事件发生时间的 UTC 值，读取时以 UTC 恢复 {@link ZonedDateTime}。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class R2dbcAsyncEventStore implements AsyncEventStore {

    /**
     * 创建事件存储 R2DBC 连接的工厂。
     */
    private final ConnectionFactory connectionFactory;
    /**
     * 管理独立响应式事务与连接释放的执行器。
     */
    private final R2dbcTransactions transactions;
    /**
     * 只使用当前订阅绑定的连接执行读写的事件仓储。
     */
    private final R2dbcStoredEventRepository repository;

    /**
     * 编码及恢复领域事件负载的序列化器。
     */
    private final EventPayloadSerializer payloadSerializer;

    /**
     * 存储初始化及其共享完成状态。
     */
    private final AtomicBoolean initialized = new AtomicBoolean(false);

    /**
     * 创建异步事件存储（默认发现并注册 Jackson 模块以支持 {@code java.time}）。
     *
     * @param connectionFactory R2DBC 连接工厂（集成方装配，可为 r2dbc-pool 池化）
     */
    public R2dbcAsyncEventStore(ConnectionFactory connectionFactory) {
        this(connectionFactory, new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 创建异步事件存储。
     *
     * @param connectionFactory R2DBC 连接工厂
     * @param payloadSerializer payload 序列化器（Jackson 2 mapper 的副本隔离语义见其构造器）
     */
    public R2dbcAsyncEventStore(ConnectionFactory connectionFactory, EventPayloadSerializer payloadSerializer) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory must not be null");
        this.transactions = new R2dbcTransactions(connectionFactory);
        this.repository = new R2dbcStoredEventRepositoryImpl();
        this.payloadSerializer = Objects.requireNonNull(payloadSerializer, "payloadSerializer must not be null");
    }

    /**
     * 在订阅线程取得租户，连接异步切换线程后只使用本次订阅捕获的值。
     *
     * @param context 订阅时可见的 Reactor 上下文
     * @return 本次订阅读写使用的租户标识
     */
    private static String tenantId(ContextView context) {
        return context.hasKey(ContextConstants.TENANT_ID)
                ? EventStoreTenant.resolve(context.get(ContextConstants.TENANT_ID))
                : EventStoreTenant.current();
    }

    /**
     * 向指定聚合的事件流追加这一批领域事件。
     *
     * <p>在同一事务内校验流版本、分配全局位置并写入整批事件。
     * 版本冲突时，整批回滚并发出 {@link AggregateVersionConflictException} 错误信号。
     * 如果在提交前取消订阅，先回滚事务，再释放连接。</p>
     *
     * <p>R2DBC 实现调用 <code>events.collectList()</code>。</p>
     *
     * @param aggregateType   聚合类型
     * @param aggregateId     聚合 ID
     * @param events          要追加的事件流（实现会先行物化，订阅一次即完成追加）
     * @param expectedVersion 期望的当前版本号（乐观锁，空流为 0）
     * @return 完成信号；版本冲突时以 {@code AggregateVersionConflictException} 失败
     */
    @Override
    public Mono<Void> append(String aggregateType, AggregateRootId aggregateId,
                             Flux<? extends DomainEvent<?>> events, long expectedVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(events, "events must not be null");
        return Mono.deferContextual(context -> {
            String tenant = tenantId(context);
            return events.collectList().flatMap(list -> list.isEmpty() ? Mono.empty()
                    : doAppend(tenant, aggregateType, aggregateId, list, expectedVersion));
        });
    }

    /**
     * 开启事务校验预期版本，追加该聚合的完整事件批次。
     *
     * @param tenant          订阅绑定的租户
     * @param aggregateType   聚合类型名称
     * @param aggregateId     聚合根标识
     * @param events          这一批次要追加到聚合流的事件
     * @param expectedVersion 本次追加期望匹配的聚合当前版本
     * @return 追加提交或失败时结束的响应式信号
     */
    private Mono<Void> doAppend(String tenant, String aggregateType, AggregateRootId aggregateId,
                                List<? extends DomainEvent<?>> events, long expectedVersion) {
        String aggregateIdString = aggregateId.asTypedString();
        return ensureInitialized().then(transactions.executeIndependent("append",
                connection -> repository.count(connection, tenant, aggregateType, aggregateIdString)
                        .flatMap(actualVersion -> {
                            if (actualVersion != expectedVersion) {
                                return Mono.error(new AggregateVersionConflictException(
                                        aggregateType, aggregateId.asString(), expectedVersion, actualVersion));
                            }
                            return insertAll(connection, tenant, aggregateType, aggregateIdString, events, expectedVersion);
                        })));
    }

    /**
     * 按聚合查询其事件流并还原已存储的事件。
     *
     * <p>R2DBC 实现调用 <code>ensureInitialized()</code>。</p>
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合 ID
     * @return 按版本升序的持久化事件流；无事件时为空流
     */
    @Override
    public Flux<AsyncStoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
        return read(aggregateType, aggregateId, 1, Long.MAX_VALUE);
    }

    /**
     * 按聚合查询其事件流并还原已存储的事件。
     *
     * <p>R2DBC 实现调用 <code>ensureInitialized()</code>。</p>
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合 ID
     * @param fromVersion   起始版本号（含）
     * @param toVersion     结束版本号（含）
     * @return 版本区间内的持久化事件流，按版本升序
     */
    @Override
    public Flux<AsyncStoredEvent> read(String aggregateType, AggregateRootId aggregateId,
                                       long fromVersion, long toVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        return select((connection, tenant) -> repository.findList(connection, tenant, aggregateType,
                aggregateId.asTypedString(), fromVersion, toVersion));
    }

    /**
     * 按全局位置读取用于投影或重放的存储事件。
     *
     * <p>通过 {@link EntityIdRegistry} 还原带类型的聚合标识。自定义标识类型需要提前注册，
     * 否则读取会失败，错误信息中会给出注册指引。</p>
     *
     * <p>R2DBC 实现调用 <code>Flux.error(new IllegalArgumentException("limit must be positive"))</code>。</p>
     *
     * @param fromPosition 起始 position（含）
     * @param limit        最大读取数量
     * @return 当前租户按全局位置升序排列的事件，非正的 limit 产生参数错误信号
     */
    @Override
    public Flux<AsyncStoredEvent> readAll(long fromPosition, int limit) {
        if (limit <= 0) {
            return Flux.error(new IllegalArgumentException("limit must be positive"));
        }
        return select((connection, tenant) -> repository.findFromPosition(connection, tenant, fromPosition, limit));
    }

    /**
     * 每次订阅解析租户并按需借用连接，读取失败、取消或结束都归还连接。
     *
     * @param read 使用订阅租户和同一连接的仓储查询
     * @return 依照仓储顺序恢复的领域事件
     */
    private Flux<AsyncStoredEvent> select(BiFunction<Connection, String, Flux<StoredEventEntity>> read) {
        return Flux.deferContextual(context -> {
            String tenant = tenantId(context);
            return ensureInitialized().thenMany(Flux.usingWhen(
                    connectionFactory.create(),
                    connection -> read.apply(connection, tenant).map(this::toAsyncStoredEvent),
                    connection -> Mono.from(connection.close())));
        });
    }

    /**
     * 使用与追加事务分开的连接初始化事件表，失败时允许重新初始化。
     *
     * @return 初始化完成信号
     */
    private Mono<Void> ensureInitialized() {
        if (initialized.get()) {
            return Mono.empty();
        }
        return Mono.usingWhen(connectionFactory.create(), repository::initialize,
                        connection -> Mono.from(connection.close()))
                .doOnSuccess(ignored -> initialized.set(true));
    }

    /**
     * 顺序写入全部事件：position 在事务内按 {@code MAX+1} 递增分配，
     * 首事件版本为 {@code expectedVersion + 1}；任一写入失败整体回滚。
     *
     * @param tenant            订阅绑定的租户
     * @param connection        当前事务使用的数据库连接
     * @param aggregateType     聚合类型
     * @param aggregateIdString 持久化使用的聚合根标识
     * @param events            按顺序追加或回放的领域事件
     * @param expectedVersion   预期的当前聚合版本
     * @return 在本批事件全部插入时完成的响应式信号
     */
    private Mono<Void> insertAll(Connection connection, String tenant, String aggregateType, String aggregateIdString,
                                 List<? extends DomainEvent<?>> events, long expectedVersion) {
        return repository.nextPosition(connection).flatMap(firstPosition ->
                Flux.fromIterable(events).index().concatMap(indexed -> {
                    long index = indexed.getT1();
                    DomainEvent<?> event = indexed.getT2();
                    StoredEventEntity row = new StoredEventEntity();
                    row.setId(IdKit.nextSnowflakeId());
                    row.setTenantId(tenant);
                    row.setCreatedTime(LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
                    row.setAggregateId(aggregateIdString);
                    row.setAggregateType(aggregateType);
                    row.setVersion(expectedVersion + index + 1);
                    row.setPosition(firstPosition + index);
                    row.setEventType(event.getClass().getName());
                    row.setEventId(event.getEventId().asString());
                    row.setCorrelationId(Objects.isNull(event.getCorrelationId()) ? null : event.getCorrelationId().asString());
                    row.setCausationId(Objects.isNull(event.getCausationId()) ? null : event.getCausationId().asString());
                    row.setPayload(payloadSerializer.serialize(event));
                    row.setTimestamp(event.getEventTimestamp().withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
                    return repository.insertData(connection, row);
                }).then());
    }

    /**
     * 按事件行中的类型恢复载荷和因果标识。历史行缺少事件标识时沿用载荷标识。
     *
     * @param row 已与驱动分离的事件行
     * @return 带有流版本和全局位置的异步事件
     */
    private AsyncStoredEvent toAsyncStoredEvent(StoredEventEntity row) {
        DomainEvent<?> event = deserializePayload(row.getPayload(), row.getEventType());
        return new AsyncStoredEvent(
                Objects.nonNull(row.getEventId()) ? EventId.valueOf(row.getEventId()) : event.getEventId(),
                row.getAggregateType(), parseAggregateId(row.getAggregateId()), row.getVersion(), row.getPosition(),
                ZonedDateTime.of(row.getTimestamp(), ZoneOffset.UTC), event,
                EventId.valueOf(row.getCorrelationId()), EventId.valueOf(row.getCausationId()));
    }

    /**
     * 按事件类型名解析 Java 类并反序列化事件负载。
     *
     * @param payload   数据库中保存的已序列化事件负载
     * @param eventType 事件的 Java 类型或持久化类型名称
     * @return 恢复出的领域事件
     */
    @SuppressWarnings("unchecked")
    private DomainEvent<?> deserializePayload(String payload, String eventType) {
        try {
            Class<?> eventClass = Class.forName(eventType);
            return payloadSerializer.deserialize(payload, (Class<? extends DomainEvent<?>>) eventClass);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Event class not found: " + eventType
                    + "（异步轨道要求类型化 DomainEvent，不做 Map 回退）", e);
        }
    }

    /**
     * 从 {@code Type:value} 还原 typed aggregate id。
     *
     * @param typedId typed id 字符串（{@link AggregateRootId#asTypedString()} 格式）
     * @return 还原的聚合根标识
     * @throws IllegalStateException 类型未注册或非聚合根标识类型时抛出（附注册指引）
     */
    private AggregateRootId parseAggregateId(String typedId) {
        int separator = typedId.indexOf(StrPool.COLON);
        if (separator <= 0) {
            throw new IllegalStateException("Invalid typed aggregate id: " + typedId);
        }
        String typeName = typedId.substring(0, separator);
        String value = typedId.substring(separator + 1);
        EntityId id = EntityIdRegistry.valueOf(typeName, value);
        if (id instanceof AggregateRootId) {
            AggregateRootId aggregateRootId = (AggregateRootId) id;
            return aggregateRootId;
        }
        throw new IllegalStateException("Aggregate id type not registered: " + typeName
                + " — 请通过 EntityIdRegistry.register(\"" + typeName + "\", ...) 注册该 id 类型的工厂");
    }
}
