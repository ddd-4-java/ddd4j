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
import io.ddd4j.core.cqrs.eventstore.*;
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

/**
 * 独立事务按批重试。传入业务会话时须预建表，失败由宿主回滚整笔业务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MybatisEventStore extends MybatisStore<EventMapper> implements EventStore {
    /**
     * 追加事件遇到并发冲突时使用的重试策略。
     */
    private final EventStoreRetry retry;
    /**
     * 事件载荷的序列化和反序列化组件。
     */
    private final EventPayloadSerializer serializer;
    /**
     * 本实例是否已完成事件表初始化。
     */
    private volatile boolean initialized;

    /**
     * 配置事件读写所用的会话和追加策略。
     *
     * @param factory 独立事务使用的 MyBatis 会话工厂
     */
    public MybatisEventStore(SqlSessionFactory factory) {
        this(factory, new EventStoreRetry());
    }

    /**
     * 配置事件读写所用的会话和追加策略。
     *
     * @param factory 独立事务使用的会话工厂
     * @param retry   事件追加冲突的重试策略
     */
    MybatisEventStore(SqlSessionFactory factory, EventStoreRetry retry) {
        this(factory, null, retry,
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 配置事件读写所用的会话和追加策略。
     *
     * @param factory    独立事务使用的会话工厂
     * @param serializer 宿主事件序列化器
     */
    public MybatisEventStore(SqlSessionFactory factory, EventPayloadSerializer serializer) {
        this(factory, null, new EventStoreRetry(), serializer);
    }

    /**
     * 配置事件读写所用的会话和追加策略。
     *
     * @param session 调用方负责提交和回滚的非自动提交会话
     */
    public MybatisEventStore(SqlSession session) {
        this(null, session, new EventStoreRetry(),
                new EventPayloadSerializer(JsonMapper.builder().findAndAddModules().build()));
    }

    /**
     * 配置事件读写所用的会话和追加策略。
     *
     * @param factory    独立事务使用的会话工厂
     * @param session    调用方提供的 MyBatis 会话
     * @param retry      事件追加冲突的重试策略
     * @param serializer 事件载荷的序列化器
     */
    private MybatisEventStore(SqlSessionFactory factory, SqlSession session, EventStoreRetry retry,
                              EventPayloadSerializer serializer) {
        super(factory, session, EventMapper.class);
        this.retry = Objects.requireNonNull(retry, "retry");
        this.serializer = Objects.requireNonNull(serializer, "serializer");
        this.initialized = !independent();
    }

    /**
     * 校验当前租户内的流版本并原子追加一批领域事件。
     *
     * @param aggregateType   事件流所属的聚合类型
     * @param aggregateId     事件流所属的聚合标识
     * @param events          按流内顺序追加的事件
     * @param expectedVersion 追加前期望的聚合版本
     */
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

    /**
     * 在同一事务内校验流版本并按顺序追加事件。
     *
     * @param type     事件所属的聚合类型
     * @param id       事件所属的聚合标识
     * @param events   按追加顺序排列的领域事件
     * @param expected 追加前期望的流版本
     */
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
                row.setId(IdKit.nextSnowflakeId());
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

    /**
     * 按聚合流版本顺序读取当前租户的事件历史。
     *
     * @param aggregateType 事件流所属的聚合类型
     * @param aggregateId   事件流所属的聚合标识
     * @return 所请求范围内的历史事件
     */
    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId) {
        return read(aggregateType, aggregateId, 1, Long.MAX_VALUE);
    }

    /**
     * 按聚合流版本顺序读取当前租户的事件历史。
     *
     * @param aggregateType 事件流所属的聚合类型
     * @param aggregateId   事件流所属的聚合标识
     * @param fromVersion   读取范围的起始版本
     * @param toVersion     读取范围的结束版本
     * @return 所请求范围内的历史事件
     */
    @Override
    public List<StoredEvent> read(String aggregateType, AggregateRootId aggregateId, long fromVersion, long toVersion) {
        Objects.requireNonNull(aggregateType, "aggregateType");
        Objects.requireNonNull(aggregateId, "aggregateId");
        ensureInitialized();
        return execute(mapper -> mapper.read(EventStoreTenant.current(), aggregateType, aggregateId.asTypedString(), fromVersion, toVersion)
                .stream().map(this::toStoredEvent).collect(Collectors.toList()));
    }

    /**
     * 从指定的全局位置起读取一批事件。
     *
     * @param fromPosition 开始读取的全局位置
     * @param limit        本轮操作的记录数上限
     * @return 按位置排列的事件批次
     */
    @Override
    public List<StoredEvent> readAll(long fromPosition, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        ensureInitialized();
        return execute(mapper -> mapper.readAll(EventStoreTenant.current(), fromPosition, limit)
                .stream().map(this::toStoredEvent).collect(Collectors.toList()));
    }

    /**
     * 首次使用时按数据库方言初始化事件表，避免重复建表。
     */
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

    /**
     * 反序列化事件行并恢复事件流元数据。
     *
     * @param row 待映射的数据行
     * @return 可交给事件读取方的历史记录
     */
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

    /**
     * 校验持久化类型能否用于领域事件反序列化。
     *
     * @param name 持久化的事件类型名称
     * @return 实现领域事件契约的类型
     */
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
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class StringAggregateRootId implements AggregateRootId {

        /**
         * Java 序列化兼容标识。
         */
        private static final long serialVersionUID = 6652084670470061437L;

        /**
         * 原始标识值，允许包含冒号。
         */
        private final String value;
        /**
         * 数据库标识中的类型前缀。
         */
        private final String type;

        /**
         * 从事件表中的类型化标识恢复聚合键。
         *
         * @param typedId 包含类型信息的聚合标识
         */
        private StringAggregateRootId(String typedId) {
            StoredAggregateId id = new StoredAggregateId(typedId);
            this.value = id.asString();
            this.type = id.getType().asString();
        }

        /**
         * 读取标识所属的实体类型。
         *
         * @return 用于区分不同实体的类型
         */
        @Override
        public EntityType getType() {
            return new StringEntityType(Objects.isNull(type) ? "String" : type);
        }

        /**
         * 读取不含类型前缀的实体键。
         *
         * @return 标识的业务值
         */
        @Override
        @JsonValue
        public String asString() {
            return value;
        }

        /**
         * 将实体类型和业务键组合为可持久化的标识。
         *
         * @return 带类型前缀的完整标识
         */
        @Override
        public String asTypedString() {
            return getType().asString() + ":" + value;
        }

        /**
         * 比较两个标识的值。
         *
         * @param other 用于比较的对象
         * @return 标识值相同时为 {@code true}
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof StringAggregateRootId
                    && asTypedString().equals(((StringAggregateRootId) other).asTypedString());
        }

        /**
         * 根据标识值计算哈希码。
         *
         * @return 与标识相等规则一致的哈希值
         */
        @Override
        public int hashCode() {
            return Objects.hashCode(value);
        }

        /**
         * 输出便于诊断的标识文本。
         *
         * @return 当前标识的文本表示
         */
        @Override
        public String toString() {
            return "StringAggregateRootId[value=" + value + "]";
        }
    }
}
