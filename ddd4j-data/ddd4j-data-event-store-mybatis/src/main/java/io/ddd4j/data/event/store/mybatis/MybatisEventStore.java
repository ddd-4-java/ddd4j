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
package io.ddd4j.data.event.store.mybatis;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.eventstore.EventDeserializer;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.core.cqrs.eventstore.StoredAggregateId;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.*;
import io.ddd4j.data.event.store.mybatis.mapper.EventMapper;
import io.ddd4j.data.mybatis.repository.MybatisStore;
import io.ddd4j.kit.lang.IdKit;
import org.apache.ibatis.mapping.VendorDatabaseIdProvider;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** 独立事务按批重试。传入业务会话时须预建表，失败由宿主回滚整笔业务。 */
public class MybatisEventStore extends MybatisStore<EventMapper> implements EventStore {
    private final EventStoreRetry retry;
    private final EventPayloadSerializer serializer;
    private volatile boolean initialized;

    /** @param factory 独立事务使用的 MyBatis 会话工厂 */
    public MybatisEventStore(SqlSessionFactory factory) {
        this(factory, new EventStoreRetry());
    }

    MybatisEventStore(SqlSessionFactory factory, EventStoreRetry retry) {
        this(factory, null, retry,
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * @param factory 独立事务使用的会话工厂
     * @param serializer 宿主事件序列化器
     */
    public MybatisEventStore(SqlSessionFactory factory, EventPayloadSerializer serializer) {
        this(factory, null, new EventStoreRetry(), serializer);
    }

    /** @param session 调用方负责提交和回滚的非自动提交会话 */
    public MybatisEventStore(SqlSession session) {
        this(null, session, new EventStoreRetry(),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    private MybatisEventStore(SqlSessionFactory factory, SqlSession session, EventStoreRetry retry,
                              EventPayloadSerializer serializer) {
        super(factory, session, EventMapper.class);
        this.retry = Objects.requireNonNull(retry, "retry");
        this.serializer = Objects.requireNonNull(serializer, "serializer");
        this.initialized = !independent();
    }

    @Override
    public void append(String aggregateType, AggregateRootId aggregateId,
                       List<? extends DomainEvent<?>> events, long expectedVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType");
        Objects.requireNonNull(aggregateId, "aggregateId");
        if (events.isEmpty()) {
            return;
        }
        ensureInitialized();
        if (!independent()) {
            insertBatch(aggregateType, aggregateId.asTypedString(), events, expectedVersion);
            return;
        }
        try {
            retry.execute("append(" + aggregateType + ")", () -> {
                insertBatch(aggregateType, aggregateId.asTypedString(), events, expectedVersion);
                return null;
            });
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Event append failed", failure);
        }
    }

    private void insertBatch(String type, String id, List<? extends DomainEvent<?>> events, long expected) {
        execute(mapper -> {
            String tenant = EventStoreTenant.current();
            long version = mapper.version(tenant, type, id);
            if (version != expected) {
                throw new AggregateVersionConflictException(type, new StoredAggregateId(id).asString(), expected, version);
            }
            long position = mapper.position();
            for (DomainEvent<?> event : events) {
                EventMapper.Row row = new EventMapper.Row();
                row.setTenantId(tenant);
                row.setId(IdKit.nextSnowflakeId(IdKit.getLastIPAddress()));
                row.setCreatedTime(LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
                row.setAggregateType(type);
                row.setAggregateId(id);
                row.setVersion(++version);
                row.setPosition(++position);
                row.setEventType(event.getClass().getName());
                row.setEventId(event.getEventId().asString());
                row.setCorrelationId(Objects.isNull(event.getCorrelationId()) ? null : event.getCorrelationId().asString());
                row.setCausationId(Objects.isNull(event.getCausationId()) ? null : event.getCausationId().asString());
                row.setPayload(serializer.serialize(event));
                row.setTimestamp(event.getEventTimestamp().withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
                mapper.insert(row);
            }
            return null;
        });
    }

    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
        return read(aggregateType, aggregateId, 1, Long.MAX_VALUE);
    }

    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId, long fromVersion, long toVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType");
        Objects.requireNonNull(aggregateId, "aggregateId");
        ensureInitialized();
        return execute(mapper -> mapper.read(EventStoreTenant.current(), aggregateType, aggregateId.asTypedString(), fromVersion, toVersion)
                .stream().map(this::toStoredEvent).collect(Collectors.toList()));
    }

    @Override
    public List<StoredEvent> readAll(long fromPosition, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        ensureInitialized();
        return execute(mapper -> mapper.readAll(EventStoreTenant.current(), fromPosition, limit)
                .stream().map(this::toStoredEvent).collect(Collectors.toList()));
    }

    private void ensureInitialized() {
        if (!initialized) {
            synchronized (this) {
                if (!initialized) {
                    // 取得数据库类型后再打开建表会话，避免在单连接池中同时占用两条连接。
                    String database = new VendorDatabaseIdProvider().getDatabaseId(
                            independentFactory().getConfiguration().getEnvironment().getDataSource());
                    execute(mapper -> {
                        mapper.createTable(database);
                        return null;
                    });
                    initialized = true;
                }
            }
        }
    }

    private StoredEvent toStoredEvent(EventMapper.Row row) {
        if (Objects.isNull(row.getTimestamp())) {
            throw new IllegalStateException("Missing persisted event timestamp");
        }
        DomainEvent<?> event = serializer.deserialize(row.getPayload(), resolveEventType(row.getEventType()));
        return new StoredEvent(EventId.valueOf(row.getEventId()), row.getAggregateType(),
                new StringAggregateRootId(row.getAggregateId()), row.getVersion(), row.getPosition(),
                row.getTimestamp().atZone(ZoneOffset.UTC), event, EventId.valueOf(row.getCorrelationId()),
                EventId.valueOf(row.getCausationId()));
    }

    @SuppressWarnings("unchecked")
    private Class<? extends DomainEvent<?>> resolveEventType(String name) {
        if (!EventDeserializer.isValidClassName(name) || !EventDeserializer.filter().allows(name)) {
            throw new IllegalStateException("Unsupported event type: " + name);
        }
        try {
            return (Class<? extends DomainEvent<?>>) Class.forName(name, false, getClass().getClassLoader())
                    .asSubclass(DomainEvent.class);
        } catch (ClassNotFoundException | ClassCastException failure) {
            throw new IllegalStateException("Unknown event type: " + name, failure);
        }
    }

    /**
     * 保留 MyBatis 已序列化标识的类名、版本和原始 value 字段。
     * 新记录单独保存类型，旧对象缺少该字段时仍按原先的 String 类型恢复。
     */
    private static final class StringAggregateRootId implements AggregateRootId {

        private static final long serialVersionUID = 6652084670470061437L;

        /** 原始标识值，允许包含冒号。 */
        private final String value;
        /** 数据库标识中的类型前缀。 */
        private final String type;

        private StringAggregateRootId(String typedId) {
            StoredAggregateId id = new StoredAggregateId(typedId);
            this.value = id.asString();
            this.type = id.getType().asString();
        }

        @Override
        public EntityType getType() {
            return new StringEntityType(Objects.isNull(type) ? "String" : type);
        }

        @Override
        @JsonValue
        public String asString() {
            return value;
        }

        @Override
        public String asTypedString() {
            return getType().asString() + ":" + value;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof StringAggregateRootId
                    && asTypedString().equals(((StringAggregateRootId) other).asTypedString());
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(value);
        }

        @Override
        public String toString() {
            return "StringAggregateRootId[value=" + value + "]";
        }
    }
}
