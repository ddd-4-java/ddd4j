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
package io.ddd4j.data.event.store.jpa;

import java.util.Collections;
import java.util.stream.Collectors;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.*;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EventId;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntity;
import io.ddd4j.data.event.store.jpa.model.StoredEventRecord;
import io.ddd4j.data.event.store.jpa.query.StoredEventQuery;
import io.ddd4j.data.event.store.jpa.repository.JpaStoredEventRepository;
import io.ddd4j.data.event.store.jpa.repository.impl.JpaStoredEventRepositoryImpl;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import javax.persistence.EntityManager;
import javax.persistence.EntityTransaction;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 基于 JPA 的 {@link EventStore} 实现（CQRS 写侧持久化）。
 *
 * <p>通过 {@link JpaStoredEventRepository} 封装持久化原语，本类专注于
 * EventStore SPI 语义：乐观锁校验、事件序列化/反序列化、事务边界管理。
 *
 * <p><b>事务管理</b></p>
 * <p>默认构造器使用编程式事务管理（{@link EntityTransaction}），在 {@code append}
 * 方法内开启事务，冲突或异常时整体回滚。调用方无需（也不应）在外层包裹事务。
 * {@code read} 和 {@code readAll} 沿用相同的事务模式。
 * 通过 {@link #participating(EntityManager)} 显式创建的实例只参与调用方已开启的
 * RESOURCE_LOCAL 事务。{@link #participatingManaged(EntityManager, Runnable)} 要求已加入托管事务。
 * 两种参与模式在操作失败时标记回滚，由宿主结束事务并管理持久化上下文。
 *
 * <p><b>payload 序列化</b></p>
 * <p>事件载荷通过 {@link EventPayloadSerializer} 序列化为 JSON 文本存储，
 * 读取时通过同一序列化器按 {@code event_type} 反序列化。
 * 定义类加载器和宿主上下文类加载器均无法解析事件类型时抛出 {@link IllegalStateException}。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
public class JpaEventStore implements EventStore {

    /**
     * 宿主提供并负责关闭的实体管理器。
     */
    protected final EntityManager entityManager;

    /**
     * 按聚合及位置查询 JPA 事件记录的仓储。
     */
    private final JpaStoredEventRepository repository;
    /**
     * 将领域事件负载写为存储格式并从存储格式恢复的序列化器。
     */
    private final EventPayloadSerializer serializer;
    /**
     * 当前 JPA 事件存储采用的事务边界。
     */
    private final TransactionMode transactionMode;
    /**
     * 托管事务写入失败时通知事务管理器标记回滚的动作。
     */
    private final Runnable markRollbackOnly;

    /**
     * 创建 JPA 事件存储。
     *
     * <p>使用默认的 {@link JpaStoredEventRepositoryImpl} 作为仓储实现。
     *
     * @param entityManager JPA 实体管理器（由调用方管理生命周期）
     * @throws NullPointerException entityManager 为 null 时抛出
     */
    public JpaEventStore(EntityManager entityManager) {
        this(entityManager, new JpaStoredEventRepositoryImpl(entityManager),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 创建 JPA 事件存储（自定义仓储）。
     *
     * @param entityManager JPA 实体管理器
     * @param repository    事件仓储实现
     * @throws NullPointerException 任一参数为 null 时抛出
     */
    public JpaEventStore(EntityManager entityManager, JpaStoredEventRepository repository) {
        this(entityManager, repository, new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 创建使用指定载荷序列化器的 JPA 事件存储。
     *
     * @param entityManager JPA 实体管理器
     * @param repository    事件仓储实现
     * @param serializer    事件载荷序列化器
     */
    public JpaEventStore(EntityManager entityManager, JpaStoredEventRepository repository,
                         EventPayloadSerializer serializer) {
        this(entityManager, repository, serializer, TransactionMode.INDEPENDENT);
    }

    /**
     * 按选定事务模式装配 JPA 事件存储。
     *
     * @param entityManager   执行持久化操作的实体管理器
     * @param repository      读取已持久化事件的仓储
     * @param serializer      事件负载的序列化器
     * @param transactionMode 写入使用的事务模式
     */
    private JpaEventStore(EntityManager entityManager, JpaStoredEventRepository repository,
                          EventPayloadSerializer serializer, TransactionMode transactionMode) {
        this(entityManager, repository, serializer, transactionMode, null);
    }

    /**
     * 为 JPA 存储装配读写组件和托管事务回滚标记。
     *
     * @param entityManager    执行持久化操作的实体管理器
     * @param repository       读取已持久化事件的仓储
     * @param serializer       事件负载的序列化器
     * @param transactionMode  写入使用的事务模式
     * @param markRollbackOnly 通知托管事务标记回滚的动作
     */
    private JpaEventStore(EntityManager entityManager, JpaStoredEventRepository repository,
                          EventPayloadSerializer serializer, TransactionMode transactionMode,
                          Runnable markRollbackOnly) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.serializer = Objects.requireNonNull(serializer, "serializer must not be null");
        this.transactionMode = Objects.requireNonNull(transactionMode, "transactionMode must not be null");
        this.markRollbackOnly = transactionMode == TransactionMode.MANAGED
                ? Objects.requireNonNull(markRollbackOnly, "markRollbackOnly must not be null") : markRollbackOnly;
    }

    /**
     * 创建参与调用方 RESOURCE_LOCAL 事务的事件存储。
     *
     * @param entityManager 调用方事务绑定的实体管理器
     * @return 仅参与当前活动事务的事件存储
     */
    public static JpaEventStore participating(EntityManager entityManager) {
        return participating(entityManager, new JpaStoredEventRepositoryImpl(entityManager),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 创建参与调用方 RESOURCE_LOCAL 事务的事件存储（自定义仓储与序列化器）。
     *
     * @param entityManager 调用方事务绑定的实体管理器
     * @param repository    使用同一事务资源的事件仓储
     * @param serializer    事件载荷序列化器
     * @return 仅参与当前活动事务的事件存储
     */
    public static JpaEventStore participating(EntityManager entityManager,
                                              JpaStoredEventRepository repository,
                                              EventPayloadSerializer serializer) {
        return new JpaEventStore(entityManager, repository, serializer, TransactionMode.PARTICIPATING);
    }

    /**
     * 创建参与容器管理事务的事件存储。
     *
     * <p>实例构造不要求事务已经激活；每次操作通过
     * {@link EntityManager#isJoinedToTransaction()} 校验当前实体管理器已经加入事务。
     *
     * @param entityManager    调用方事务绑定的实体管理器
     * @param markRollbackOnly 标记当前容器事务只能回滚的回调
     * @return 仅参与当前容器管理事务的事件存储
     */
    public static JpaEventStore participatingManaged(EntityManager entityManager, Runnable markRollbackOnly) {
        Objects.requireNonNull(entityManager, "entityManager must not be null");
        Objects.requireNonNull(markRollbackOnly, "markRollbackOnly must not be null");
        return participatingManaged(entityManager, new JpaStoredEventRepositoryImpl(entityManager),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()), markRollbackOnly);
    }

    /**
     * 创建参与容器管理事务的事件存储（自定义仓储与序列化器）。
     *
     * @param entityManager    调用方事务绑定的实体管理器
     * @param repository       使用同一事务资源的事件仓储
     * @param serializer       事件载荷序列化器
     * @param markRollbackOnly 标记当前容器事务只能回滚的回调
     * @return 仅参与当前容器管理事务的事件存储
     */
    public static JpaEventStore participatingManaged(EntityManager entityManager,
                                                     JpaStoredEventRepository repository,
                                                     EventPayloadSerializer serializer,
                                                     Runnable markRollbackOnly) {
        Objects.requireNonNull(entityManager, "entityManager must not be null");
        Objects.requireNonNull(repository, "repository must not be null");
        Objects.requireNonNull(serializer, "serializer must not be null");
        Objects.requireNonNull(markRollbackOnly, "markRollbackOnly must not be null");
        return new JpaEventStore(entityManager, repository, serializer, TransactionMode.MANAGED,
                markRollbackOnly);
    }

    /**
     * 向指定聚合的事件流追加这一批领域事件。
     *
     * <p>流版本与 {@code expectedVersion} 不一致时抛出 {@link AggregateVersionConflictException}。
     * 非空批次通过校验后，仓储只锁定一次已有的末行，再依次分配全局位置并持久化。
     * 写入完成时调用 {@link EntityManager#flush()}，仅独立模式清理持久化上下文。
     * 空批次不分配位置，参与模式仍校验宿主事务。
     *
     * @param aggregateType   聚合类型
     * @param aggregateId     聚合 ID
     * @param events          要追加的事件，允许空列表
     * @param expectedVersion 期望的当前版本号（乐观锁，空流为 0）
     */
    @Override
    public void append(String aggregateType, AggregateRootId aggregateId,
                       List<? extends DomainEvent<?>> events, long expectedVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(events, "events must not be null");
        if (events.isEmpty() && transactionMode == TransactionMode.INDEPENDENT) {
            return;
        }
        executeInTransaction(() -> {
            if (events.isEmpty()) {
                return null;
            }
            if (transactionMode == TransactionMode.INDEPENDENT) {
                entityManager.clear();
            }

            String tenantId = EventStoreTenant.current();
            String typedId = aggregateId.asTypedString();
            long currentVersion = repository.count(StoredEventQuery.stream(aggregateType, typedId));
            if (currentVersion != expectedVersion) {
                throw new AggregateVersionConflictException(
                        aggregateType, aggregateId.asString(), expectedVersion, currentVersion);
            }

            repository.lockLatestPosition();
            long version = expectedVersion;
            for (DomainEvent<?> event : events) {
                StoredEventEntity entity = new StoredEventEntity(tenantId);
                entity.setAggregateType(aggregateType);
                entity.setAggregateId(typedId);
                entity.setVersion(++version);
                entity.setPosition(repository.nextPosition());
                entity.setEventType(event.getClass().getName());
                entity.setEventId(event.getEventId().asString());
                entity.setCorrelationId(Objects.isNull(event.getCorrelationId()) ? null : event.getCorrelationId().asString());
                entity.setCausationId(Objects.isNull(event.getCausationId()) ? null : event.getCausationId().asString());
                entity.setPayload(serializer.serialize(event));
                entity.setTimestamp(event.getEventTimestamp().toInstant());
                repository.insertData(entity);
            }

            // 触发 Hibernate 批量 INSERT：先 flush 把所有未刷盘的 SQL 发到 DB；
            // 仅独立模式再 clear 释放 persistence context 中的 entity（避免 OOM）。
            entityManager.flush();
            if (transactionMode == TransactionMode.INDEPENDENT) {
                entityManager.clear();
            }
            return null;
        });
    }

    /**
     * 按聚合查询其事件流并还原已存储的事件。
     *
     * <p>按版本升序读取指定聚合的全部事件。
     * 事件载荷通过 {@link EventPayloadSerializer} 反序列化，事件类不存在时抛出异常。
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合 ID
     * @return 按版本升序的持久化事件；无事件时为空列表
     */
    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        return executeInTransaction(() -> repository.findList(
                        StoredEventQuery.stream(aggregateType, aggregateId.asTypedString()))
                .stream()
                .map(this::toStoredEvent)
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList)));
    }

    /**
     * 按聚合查询其事件流并还原已存储的事件。
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合 ID
     * @param fromVersion   起始版本号（含）
     * @param toVersion     结束版本号（含）
     * @return 版本区间内的持久化事件，按版本升序
     */
    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId,
                                  long fromVersion, long toVersion) {
        return executeInTransaction(() -> repository.findList(
                        StoredEventQuery.stream(aggregateType, aggregateId.asTypedString())
                                .between(StoredEventRecord::getVersion, fromVersion, toVersion))
                .stream()
                .map(this::toStoredEvent)
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList)));
    }

    /**
     * 按全局位置读取用于投影或重放的存储事件。
     *
     * <p>按全局 position 升序分页读取事件。
     *
     * <p>满足 <code>limit &lt;= 0</code> 时抛出 <code>IllegalArgumentException</code>。</p>
     *
     * @param fromPosition 起始 position（含）
     * @param limit        最大读取数量
     * @return position 升序的持久化事件
     */
    @Override
    public List<StoredEvent> readAll(long fromPosition, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return executeInTransaction(() -> repository.findList(StoredEventQuery.fromPosition(fromPosition), limit)
                .stream()
                .map(this::toStoredEvent)
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList)));
    }

    /**
     * 根据配置选择独立、参与式或调用方托管的事务执行路径。
     *
     * @param <T>       事务操作的返回类型
     * @param operation 在选定事务边界内运行的操作
     * @return 事务操作结果
     */
    private <T> T executeInTransaction(Supplier<T> operation) {
        if (transactionMode == TransactionMode.PARTICIPATING) {
            return executeParticipating(operation);
        }
        if (transactionMode == TransactionMode.MANAGED) {
            return executeManaged(operation);
        }

        return JpaAggregateRepository.executeIndependent(entityManager,
                "JpaEventStore requires an EntityManager without an active transaction", operation);
    }

    /**
     * 在已开启的资源本地事务内执行事件写入，失败时标记回滚。
     *
     * @param <T>       写入操作的返回类型
     * @param operation 在选定事务边界内运行的操作
     * @return 事件写入操作的返回结果
     * @throws IllegalStateException 不存在可参与的调用方事务
     */
    private <T> T executeParticipating(Supplier<T> operation) {
        EntityTransaction tx = entityManager.getTransaction();
        if (!tx.isActive()) {
            throw new IllegalStateException("An active caller transaction is required");
        }
        try {
            return operation.get();
        } catch (RuntimeException | Error failure) {
            preserveRollbackMarkingFailure(failure, tx::setRollbackOnly);
            throw failure;
        }
    }

    /**
     * 使用已加入调用方事务的 EntityManager 执行写入。
     *
     * @param <T>       写入操作的返回类型
     * @param operation 在选定事务边界内运行的操作
     * @return 事件写入操作的返回结果
     * @throws IllegalStateException 实体管理器尚未加入调用方事务
     */
    private <T> T executeManaged(Supplier<T> operation) {
        if (!entityManager.isJoinedToTransaction()) {
            throw new IllegalStateException("An EntityManager joined to the caller transaction is required");
        }
        try {
            return operation.get();
        } catch (RuntimeException | Error failure) {
            preserveRollbackMarkingFailure(failure, markRollbackOnly);
            throw failure;
        }
    }

    /**
     * 执行回滚标记，并将标记失败作为原操作异常的抑制异常保留。
     *
     * @param failure        业务操作原先抛出的异常
     * @param rollbackMarker 请求回滚当前事务的动作
     */
    private void preserveRollbackMarkingFailure(Throwable failure, Runnable rollbackMarker) {
        try {
            rollbackMarker.run();
        } catch (RuntimeException | Error markingFailure) {
            if (markingFailure != failure) {
                failure.addSuppressed(markingFailure);
            }
        }
    }

    /**
     * 将仓储快照转换为 core {@link StoredEvent}。
     *
     * <p>事件类型通过显式存储的 class name 还原，payload 通过强类型序列化器反序列化。
     *
     * @param entity 当前租户内的独立快照
     * @return 重建的存储事件
     */
    private StoredEvent toStoredEvent(StoredEventRecord entity) {
        DomainEvent<?> event = serializer.deserialize(entity.getPayload(), resolveEventType(entity.getEventType()));
        return new StoredEvent(
                EventId.valueOf(entity.getEventId()),
                entity.getAggregateType(),
                new StoredAggregateId(entity.getAggregateId()),
                entity.getVersion(),
                entity.getPosition(),
                ZonedDateTime.ofInstant(entity.getTimestamp(), ZoneOffset.UTC),
                event,
                EventId.valueOf(entity.getCorrelationId()),
                EventId.valueOf(entity.getCausationId()));
    }

    /**
     * 解析存储的事件类。
     *
     * <p>优先使用存储组件的加载器，找不到事件类时尝试宿主线程的上下文加载器。
     *
     * @param eventType 事件类型全限定名
     * @return 领域事件类型
     * @throws IllegalStateException 事件类不存在或不是领域事件
     */
    @SuppressWarnings("unchecked")
    private Class<? extends DomainEvent<?>> resolveEventType(String eventType) {
        ClassLoader definingLoader = JpaEventStore.class.getClassLoader();
        Class<?> eventClass;
        try {
            eventClass = Class.forName(eventType, false, definingLoader);
        } catch (ClassNotFoundException exception) {
            // 独立部署的宿主应用可能使用单独的加载器加载领域事件。
            ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
            if (Objects.isNull(contextLoader) || contextLoader == definingLoader) {
                throw new IllegalStateException("Unknown event type: " + eventType, exception);
            }
            try {
                eventClass = Class.forName(eventType, false, contextLoader);
            } catch (ClassNotFoundException contextException) {
                exception.addSuppressed(contextException);
                throw new IllegalStateException("Unknown event type: " + eventType, exception);
            }
        }
        if (!DomainEvent.class.isAssignableFrom(eventClass)) {
            throw new IllegalStateException("Invalid event type: " + eventType);
        }
        return (Class<? extends DomainEvent<?>>) eventClass;
    }

    /**
     * 标识 JPA 事件存储使用独立事务、调用方事务或托管事务的方式。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 3.0.0
     */
    private enum TransactionMode {
        /**
         * 事件存储自行开启并提交事务。
         */
        INDEPENDENT,
        /**
         * 事件写入参与已存在的调用方事务。
         */
        PARTICIPATING,
        /**
         * 由外部事务设施管理事务边界。
         */
        MANAGED
    }
}
