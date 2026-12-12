/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package io.ddd4j.data.event.store.panache;

import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventEntity;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import java.util.function.Supplier;
import io.ddd4j.data.jpa.repository.JpaStore;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.*;
import javax.persistence.EntityManager;
import javax.persistence.NoResultException;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Objects;

/**
 * 基于 Quarkus Hibernate ORM Panache 的强类型 {@link EventStore} 实现。
 *
 * <p>该实现与 JPA/MyBatis adapter 共享 Core EventStore 契约：以聚合类型、聚合标识和
 * 版本定位流，保存事件元数据，并在读取时按显式事件类型反序列化。位置号遵循共同契约的
 * 已有的唯一约束和重试策略，避免丢失并发恢复能力。
 */
public class PanacheEventStore extends JpaStore implements EventStore {

    /**
     * 在数据库可重试故障后重新执行操作的策略。
     */
    private final EventStoreRetry retry;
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
     * 使用 Quarkus 管理的实体管理器，每次追加或位置冲突重试都使用新的 JTA 事务。
     * @param entityManager 容器提供的事务作用域代理
     * @return 容器事务模式的事件存储
     */
    public static PanacheEventStore managed(EntityManager entityManager) {
        return new PanacheEventStore(entityManager, new EventStoreRetry(),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()), true);
    }

    private PanacheEventStore(EntityManager entityManager, EventStoreRetry retry,
                              EventPayloadSerializer serializer, boolean managed) {
        super(entityManager);
        this.managed = managed;
        this.retry = Objects.requireNonNull(retry, "retry must not be null");
        this.serializer = Objects.requireNonNull(serializer, "serializer must not be null");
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

        retry.execute("append(" + aggregateType + ":" + aggregateId.asString() + ")", () -> {
            Supplier<Void> write = () -> {
                entityManager.clear();

                long actualVersion = findCurrentVersion(aggregateType, aggregateId.asString());
                if (actualVersion != expectedVersion) {
                    throw new AggregateVersionConflictException(
                            aggregateType, aggregateId.asString(), expectedVersion, actualVersion);
                }

                long version = expectedVersion;
                long position = nextPosition();
                for (DomainEvent<?> event : events) {
                    PanacheStoredEventEntity entity = new PanacheStoredEventEntity();
                    entity.aggregateType = aggregateType;
                    entity.aggregateId = aggregateId.asString();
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
                inLocalTransaction("PanacheEventStore append requires an inactive transaction", write);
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
                        "SELECT e FROM PanacheStoredEventEntity e WHERE e.aggregateType = :aggregateType "
                                + "AND e.aggregateId = :aggregateId ORDER BY e.version ASC",
                        PanacheStoredEventEntity.class)
                .setParameter("aggregateType", aggregateType)
                .setParameter("aggregateId", aggregateId.asString())
                .getResultList()
                .stream()
                .map(this::toStoredEvent)
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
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
                        "SELECT e FROM PanacheStoredEventEntity e WHERE e.aggregateType = :aggregateType "
                                + "AND e.aggregateId = :aggregateId AND e.version BETWEEN :fromVersion AND :toVersion "
                                + "ORDER BY e.version ASC",
                        PanacheStoredEventEntity.class)
                .setParameter("aggregateType", aggregateType)
                .setParameter("aggregateId", aggregateId.asString())
                .setParameter("fromVersion", fromVersion)
                .setParameter("toVersion", toVersion)
                .getResultList()
                .stream()
                .map(this::toStoredEvent)
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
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
        return entityManager.createQuery(
                        "SELECT e FROM PanacheStoredEventEntity e WHERE e.position >= :fromPosition "
                                + "ORDER BY e.position ASC",
                        PanacheStoredEventEntity.class)
                .setParameter("fromPosition", fromPosition)
                .setMaxResults(limit)
                .getResultList()
                .stream()
                .map(this::toStoredEvent)
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * 统计该聚合已持久化的事件以获得当前版本。
     *
     * @param aggregateType 聚合类型名称
     * @param aggregateId   聚合根标识
     * @return 用于乐观锁校验的聚合当前版本
     */
    private long findCurrentVersion(String aggregateType, String aggregateId) {
        try {
            Long count = entityManager.createQuery(
                            "SELECT COUNT(e) FROM PanacheStoredEventEntity e WHERE e.aggregateType = :aggregateType "
                                    + "AND e.aggregateId = :aggregateId",
                            Long.class)
                    .setParameter("aggregateType", aggregateType)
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
                new StringAggregateRootId(entity.aggregateId),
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

    /**
     * 将事件存储中的字符串标识适配为聚合根标识。
     */
    private final static class StringAggregateRootId implements AggregateRootId {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;
        /**
         * 用于描述字符串聚合标识的实体类型。
         */
        private static final StringEntityType TYPE = new StringEntityType("String");
        /**
         * 从存储记录中读取的原始字符串标识。
         */
        private final String value;

        /**
         * 从持久化字符串恢复聚合根标识。
         *
         * @param value 原始标识文本
         */
        @JsonCreator()
        private StringAggregateRootId(@JsonProperty("value") String value) {
            this.value = value;
        }

        /**
         * 返回当前值或标识公开的类型。
         *
         * @return 实际返回<code>TYPE</code>，供调用方取得当前值
         */
        @Override
        public EntityType getType() {
            return TYPE;
        }

        /**
         * 返回聚合或实体标识的业务字符串。
         *
         * @return 不含类型标记的业务标识
         */
        @Override
        @JsonValue
        public String asString() {
            return value;
        }

        /**
         * 返回带类型前缀的标识字符串。
         *
         * <p>此实现调用 <code>TYPE.asString()</code>。</p>
         *
         * @return 包含类型标记的标识
         */
        @Override
        public String asTypedString() {
            return TYPE.asString() + ":" + value;
        }

        /**
         * 读取<code>value</code> 字段。
         *
         * @return <code>value</code> 字段
         */
        @JsonProperty("value")
        public String value() {
            return value;
        }

        /**
         * 根据<code>value</code>比较对象的值是否相等。
         *
         * <p>只比较运行时类型相同的对象。</p>
         *
         * @param obj 用来比较或转换的输入对象
         * @return 对象满足此实现的相等条件时为真
         */
        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (Objects.isNull(obj) || getClass() != obj.getClass()) {
                return false;
            }
            StringAggregateRootId other = (StringAggregateRootId) obj;
            return Objects.equals(this.value, other.value);
        }

        /**
         * 计算与对象相等条件一致的哈希值。
         *
         * @return 由参与相等比较的状态计算出的哈希值
         */
        @Override
        public int hashCode() {
            int result = 0;
            result = 31 * result + Objects.hashCode(value);
            return result;
        }

        /**
         * 生成用于调试和日志的对象描述，包含<code>value</code>。
         *
         * @return 表示当前对象状态的字符串
         */
        @Override
        public String toString() {
            return "StringAggregateRootId[value=" + value + "]";
        }
    }
}
