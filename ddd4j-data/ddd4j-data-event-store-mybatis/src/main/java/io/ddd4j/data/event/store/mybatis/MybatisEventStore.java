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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.cqrs.eventstore.EventDeserializer;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.cqrs.eventstore.jackson.EventPayloadSerializer;
import io.ddd4j.core.ddd.event.*;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** 独立事务按批重试。传入业务会话时须预建表，失败由宿主回滚整笔业务。 */
public class MybatisEventStore implements EventStore {
    private final StoreSessions<EventMapper> sessions;
    private final EventStoreRetry retry;
    private final EventPayloadSerializer serializer;
    private volatile boolean initialized;

    /** @param factory 独立事务使用的 MyBatis 会话工厂 */
    public MybatisEventStore(SqlSessionFactory factory) {
        this(factory, new EventStoreRetry());
    }

    MybatisEventStore(SqlSessionFactory factory, EventStoreRetry retry) {
        this(new StoreSessions<>(factory, null, EventMapper.class), retry,
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * @param factory 独立事务使用的会话工厂
     * @param serializer 宿主事件序列化器
     */
    public MybatisEventStore(SqlSessionFactory factory, EventPayloadSerializer serializer) {
        this(new StoreSessions<>(factory, null, EventMapper.class), new EventStoreRetry(), serializer);
    }

    /** @param session 调用方负责提交和回滚的非自动提交会话 */
    public MybatisEventStore(SqlSession session) {
        this(new StoreSessions<>(null, session, EventMapper.class), new EventStoreRetry(),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    private MybatisEventStore(StoreSessions<EventMapper> sessions, EventStoreRetry retry, EventPayloadSerializer serializer) {
        this.sessions = sessions;
        this.retry = Objects.requireNonNull(retry, "retry");
        this.serializer = Objects.requireNonNull(serializer, "serializer");
        this.initialized = !sessions.independent();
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
        if (!sessions.independent()) {
            insertBatch(aggregateType, aggregateId.asString(), events, expectedVersion);
            return;
        }
        try {
            retry.execute("append(" + aggregateType + ")", () -> {
                insertBatch(aggregateType, aggregateId.asString(), events, expectedVersion);
                return null;
            });
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Event append failed", failure);
        }
    }

    private void insertBatch(String type, String id, List<? extends DomainEvent<?>> events, long expected) {
        sessions.execute(mapper -> {
            long version = mapper.version(type, id);
            if (version != expected) {
                throw new AggregateVersionConflictException(type, id, expected, version);
            }
            long position = mapper.position();
            for (DomainEvent<?> event : events) {
                EventMapper.Row row = new EventMapper.Row();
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
        return sessions.execute(mapper -> mapper.read(aggregateType, aggregateId.asString(), fromVersion, toVersion)
                .stream().map(this::toStoredEvent).collect(Collectors.toList()));
    }

    @Override
    public List<StoredEvent> readAll(long fromPosition, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        ensureInitialized();
        return sessions.execute(mapper -> mapper.readAll(fromPosition, limit)
                .stream().map(this::toStoredEvent).collect(Collectors.toList()));
    }

    private void ensureInitialized() {
        if (!initialized) {
            synchronized (this) {
                if (!initialized) {
                    sessions.execute(mapper -> {
                        mapper.createTable();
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

    private static final class StringAggregateRootId implements AggregateRootId {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 6652084670470061437L;
        /**
         * 反序列化字符串聚合标识时使用的实体类型。
         */
        private static final StringEntityType TYPE = new StringEntityType("String");
        /**
         * 来自事件记录的原始字符串标识。
         */
        private final String value;

        /**
         * 将持久化记录里的字符串包装成聚合根标识。
         *
         * @param value 聚合根标识的原始字符串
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
