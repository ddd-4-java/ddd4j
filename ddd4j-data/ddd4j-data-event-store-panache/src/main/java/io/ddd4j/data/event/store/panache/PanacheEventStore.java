/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package io.ddd4j.data.event.store.panache;

import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.*;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EventId;
import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventEntity;
import io.ddd4j.data.jpa.id.SnowflakeIdGenerator;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 基于 Quarkus Hibernate ORM Panache 的强类型 {@link EventStore} 实现。
 *
 * <p>该实现与 JPA/MyBatis adapter 共享 Core EventStore 契约：以聚合类型、聚合标识和
 * 版本定位流，保存事件元数据，并在读取时按显式事件类型反序列化。位置号遵循共同契约的
 * 已有的唯一约束和重试策略，避免丢失并发恢复能力。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class PanacheEventStore implements EventStore {

    /**
     * 宿主提供并负责关闭的实体管理器。
     */
    protected final EntityManager entityManager;

    /**
     * 在数据库可重试故障后重新执行操作的策略。
     */
    private final EventStoreRetry retry;
    /**
     * 是否使用宿主提供的事务管理。
     */
    private final boolean managed;
    /**
     * 将领域事件负载写为存储格式并从存储格式恢复的序列化器。
     */
    private final EventPayloadSerializer serializer;

    /**
     * 创建 Panache 事件存储。
     *
     * @param entityManager JPA EntityManager
     */
    public PanacheEventStore(EntityManager entityManager) {
        this(entityManager, new EventStoreRetry(),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 创建带重试策略的 Panache 事件存储。
     *
     * @param entityManager JPA EntityManager
     * @param retry         position 唯一约束冲突的重试策略
     */
    public PanacheEventStore(EntityManager entityManager, EventStoreRetry retry) {
        this(entityManager, retry, new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 用给定值初始化 <code>PanacheEventStore</code> 实例。
     *
     * @param entityManager 执行 JPA 查询和持久化操作的实体管理器
     * @param retry         <code>retry</code> 字段
     * @param serializer    <code>serializer</code> 字段
     */
    PanacheEventStore(EntityManager entityManager, EventStoreRetry retry, EventPayloadSerializer serializer) {
        this(entityManager, retry, serializer, false);
    }

    /**
     * 绑定事件持久化上下文和事务管理方式。
     *
     * @param entityManager 当前持久化上下文的实体管理器
     * @param retry         事件追加冲突的重试策略
     * @param serializer    事件载荷的序列化器
     * @param managed       是否由宿主管理事务
     */
    private PanacheEventStore(EntityManager entityManager, EventStoreRetry retry,
                              EventPayloadSerializer serializer, boolean managed) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
        this.managed = managed;
        this.retry = Objects.requireNonNull(retry, "retry must not be null");
        this.serializer = Objects.requireNonNull(serializer, "serializer must not be null");
    }

    /**
     * 使用 Quarkus 管理的实体管理器，每次追加或位置冲突重试都使用新的 JTA 事务。
     *
     * @param entityManager 容器提供的事务作用域代理
     * @return 容器事务模式的事件存储
     */
    public static PanacheEventStore managed(EntityManager entityManager) {
        return new PanacheEventStore(entityManager, new EventStoreRetry(),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()), true);
    }

    /**
     * 以聚合类型和聚合标识追加事件；版本冲突使用统一异常表示，位置号冲突可重试。
     * 追加操作自行管理资源本地事务，调用时 EntityManager 的事务须处于空闲状态。
     *
     * @param aggregateType   聚合类型
     * @param aggregateId     聚合根标识
     * @param events          按顺序追加或回放的领域事件
     * @param expectedVersion 预期的当前聚合版本
     */
    @Override
    public void append(String aggregateType, AggregateRootId aggregateId,
                       List<? extends DomainEvent<?>> events, long expectedVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(events, "events must not be null");
        if (events.isEmpty()) {
            return;
        }

        String tenantId = EventStoreTenant.current();
        retry.execute("append(" + aggregateType + ":" + aggregateId.asString() + ")", () -> {
            Supplier<Void> write = () -> {
                entityManager.clear();

                long actualVersion = findCurrentVersion(tenantId, aggregateType, aggregateId.asTypedString());
                if (actualVersion != expectedVersion) {
                    throw new AggregateVersionConflictException(
                            aggregateType, aggregateId.asString(), expectedVersion, actualVersion);
                }

                long version = expectedVersion;
                long position = nextPosition();
                for (DomainEvent<?> event : events) {
                    PanacheStoredEventEntity entity = new PanacheStoredEventEntity();
                    entity.id = SnowflakeIdGenerator.nextId();
                    entity.tenantId = tenantId;
                    entity.setCreatedTime(LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
                    entity.aggregateType = aggregateType;
                    entity.aggregateId = aggregateId.asTypedString();
                    entity.version = ++version;
                    entity.position = position++;
                    entity.eventType = event.getClass().getName();
                    entity.eventId = event.getEventId().asString();
                    entity.correlationId = Objects.isNull(event.getCorrelationId()) ? null : event.getCorrelationId().asString();
                    entity.causationId = Objects.isNull(event.getCausationId()) ? null : event.getCausationId().asString();
                    entity.payload = serializer.serialize(event);
                    entity.timestamp = event.getEventTimestamp().toInstant();
                    entityManager.persist(entity);
                }

                entityManager.flush();
                entityManager.clear();
                return null;
            };
            if (managed) {
                PanacheTransactions.requiringNew(write);
            } else {
                JpaAggregateRepository.executeIndependent(entityManager,
                        "PanacheEventStore append requires an inactive transaction", write);
            }
        });
    }

    /**
     * 按版本升序读取一个聚合流。
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合根标识
     * @return 按版本顺序返回的领域事件流
     */
    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        return entityManager.createQuery(
                        "SELECT e FROM PanacheStoredEventEntity e WHERE e.tenantId = :tenant AND e.aggregateType = :aggregateType "
                                + "AND e.aggregateId = :aggregateId ORDER BY e.version ASC",
                        PanacheStoredEventEntity.class)
                .setParameter("aggregateType", aggregateType)
                .setParameter("tenant", EventStoreTenant.current())
                .setParameter("aggregateId", aggregateId.asTypedString())
                .getResultList()
                .stream()
                .map(this::toStoredEvent)
                .toList();
    }

    /**
     * 按闭合版本区间读取一个聚合流。
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合根标识
     * @param fromVersion   读取起始版本
     * @param toVersion     读取结束版本
     * @return 按版本顺序返回的领域事件流
     */
    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId,
                                  long fromVersion, long toVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        return entityManager.createQuery(
                        "SELECT e FROM PanacheStoredEventEntity e WHERE e.tenantId = :tenant AND e.aggregateType = :aggregateType "
                                + "AND e.aggregateId = :aggregateId AND e.version BETWEEN :fromVersion AND :toVersion "
                                + "ORDER BY e.version ASC",
                        PanacheStoredEventEntity.class)
                .setParameter("aggregateType", aggregateType)
                .setParameter("tenant", EventStoreTenant.current())
                .setParameter("aggregateId", aggregateId.asTypedString())
                .setParameter("fromVersion", fromVersion)
                .setParameter("toVersion", toVersion)
                .getResultList()
                .stream()
                .map(this::toStoredEvent)
                .toList();
    }

    /**
     * 按全局 position 升序分页读取事件。
     *
     * @param fromPosition 起始流位置
     * @param limit        本次最多读取的记录数
     * @return 按全局位置排序的事件
     */
    @Override
    public List<StoredEvent> readAll(long fromPosition, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return entityManager.createQuery(
                        "SELECT e FROM PanacheStoredEventEntity e WHERE e.tenantId = :tenant AND e.position >= :fromPosition "
                                + "ORDER BY e.position ASC",
                        PanacheStoredEventEntity.class)
                .setParameter("tenant", EventStoreTenant.current())
                .setParameter("fromPosition", fromPosition)
                .setMaxResults(limit)
                .getResultList()
                .stream()
                .map(this::toStoredEvent)
                .toList();
    }

    /**
     * 统计该聚合已持久化的事件以获得当前版本。
     *
     * @param tenantId      当前租户
     * @param aggregateType 聚合类型名称
     * @param aggregateId   聚合根标识
     * @return 用于乐观锁校验的聚合当前版本
     */
    private long findCurrentVersion(String tenantId, String aggregateType, String aggregateId) {
        try {
            Long count = entityManager.createQuery(
                            "SELECT COUNT(e) FROM PanacheStoredEventEntity e WHERE e.tenantId = :tenant AND e.aggregateType = :aggregateType "
                                    + "AND e.aggregateId = :aggregateId",
                            Long.class)
                    .setParameter("aggregateType", aggregateType)
                    .setParameter("tenant", tenantId)
                    .setParameter("aggregateId", aggregateId)
                    .getSingleResult();
            return Objects.isNull(count) ? 0L : count;
        } catch (NoResultException exception) {
            return 0L;
        }
    }

    /**
     * 在事件表最大全局位置的基础上生成下一位置。
     *
     * @return 准备写入事件的位置
     */
    private long nextPosition() {
        try {
            Long maximum = entityManager.createQuery(
                            "SELECT COALESCE(MAX(e.position), 0) FROM PanacheStoredEventEntity e", Long.class)
                    .getSingleResult();
            return (Objects.isNull(maximum) ? 0L : maximum) + 1L;
        } catch (NoResultException exception) {
            return 1L;
        }
    }

    /**
     * 读取持久化行的事件类型并解码负载，恢复存储事件。
     *
     * @param entity 数据库返回的持久化实体
     * @return 供事件读取入口返回的存储事件
     */
    private StoredEvent toStoredEvent(PanacheStoredEventEntity entity) {
        DomainEvent<?> payload = serializer.deserialize(entity.payload, resolveEventType(entity.eventType));
        return new StoredEvent(
                EventId.valueOf(entity.eventId),
                entity.aggregateType,
                new StoredAggregateId(entity.aggregateId),
                entity.version,
                entity.position,
                ZonedDateTime.ofInstant(entity.timestamp, ZoneOffset.UTC),
                payload,
                EventId.valueOf(entity.correlationId),
                EventId.valueOf(entity.causationId));
    }

    /**
     * 按持久化的全限定类名解析事件负载类型。
     *
     * @param eventType 事件的 Java 类型或持久化类型名称
     * @return 用于反序列化的领域事件类
     */
    @SuppressWarnings("unchecked")
    private Class<? extends DomainEvent<?>> resolveEventType(String eventType) {
        try {
            return (Class<? extends DomainEvent<?>>) Class.forName(eventType);
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException("Unknown event type: " + eventType, exception);
        }
    }
}
