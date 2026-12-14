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

import lombok.extern.slf4j.Slf4j;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.constant.EventStoreConstants;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.ddd.event.*;
import io.r2dbc.spi.*;
import org.junit.jupiter.api.*;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static io.r2dbc.spi.ConnectionFactoryOptions.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * PostgreSQL 容器轨：验证 R2DBC EventStore 自身 DDL 与事件往返。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 1.0.x
 */
@Slf4j
class R2dbcEventStorePostgresIT {

    /**
     * 测试事件流中使用的聚合类型名称。
     */
    private static final String ORDER_TYPE = "Order";
    /**
     * 为受测 R2DBC 组件提供数据库连接的工厂。
     */
    private ConnectionFactory connectionFactory;
    /**
     * 读取及追加领域事件的事件存储。
     */
    private EventStore eventStore;

    /** 验证<code>PostgresEventStoreContainerSupport.POSTGRES.isRunning()</code>为真。 */
    @BeforeAll
    static void ensureContainerStarted() {
        // 进程级单例夹具：Docker 不可用则整组跳过
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Docker is not available");
        assertThat(PostgresEventStoreContainerSupport.POSTGRES.isRunning()).isTrue();
        log.info("R2DBC_PG_IT_CONTAINER=started image="
                + PostgresEventStoreContainerSupport.POSTGRES.getDockerImageName());
    }

    /** 执行 <code>note Singleton Lifecycle</code> 对应的处理。 */
    @AfterAll
    static void noteSingletonLifecycle() {
        // 进程级单例容器不在此关闭：同一 JVM 内可能还有其它 IT 复用（JVM 退出时由 Ryuk 回收）
    }

    /**
     * 测试前依次注册<code>EntityIdRegistry</code>。
     */
    @BeforeEach
    void setUp() {
        PostgreSQLContainer<?> postgres = PostgresEventStoreContainerSupport.POSTGRES;
        connectionFactory = ConnectionFactories.get(ConnectionFactoryOptions.builder()
                .option(DRIVER, "postgresql")
                .option(HOST, postgres.getHost())
                .option(PORT, postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT))
                .option(DATABASE, postgres.getDatabaseName())
                .option(USER, postgres.getUsername())
                .option(PASSWORD, postgres.getPassword())
                .option(Option.valueOf("schema"), "public")
                .build());
        EntityIdRegistry.register(TestAggregateRootId.TYPE_NAME, TestAggregateRootId::new);
        eventStore = new R2dbcEventStore(connectionFactory);
    }

    /**
     * 测试后依次注销<code>EntityIdRegistry</code>、关闭<code>connection</code>。
     */
    @AfterEach
    void tearDown() {
        EntityIdRegistry.unregister(TestAggregateRootId.TYPE_NAME);
        Connection connection = Mono.from(connectionFactory.create()).block();
        if (Objects.nonNull(connection)) {
            Mono.from(connection.createStatement("DROP TABLE IF EXISTS " + EventStoreConstants.TABLE_NAME).execute()).block();
            Mono.from(connection.close()).block();
        }
    }

    /**
     * 验证<code>events</code> 的大小为 <code>1</code>，<code>events.get(0).aggregateType()</code> 等于 <code>ORDER_TYPE</code>，<code>events.get(0).eventId()</code> 等于 <code>event.getEventId()</code>。
     */
    @Test
    void appendAndReadShouldRoundTripTypedMetadataOnPostgres() {
        TestAggregateRootId orderId = new TestAggregateRootId("order-pg-1");
        OrderCreatedEvent event = new OrderCreatedEvent(orderId);

        eventStore.append(ORDER_TYPE, orderId, Collections.singletonList(event), 0);

        List<StoredEvent> events = eventStore.read(ORDER_TYPE, orderId);
        assertThat(events).hasSize(1);
        assertThat(events.get(0).aggregateType()).isEqualTo(ORDER_TYPE);
        assertThat(events.get(0).aggregateId()).isEqualTo(orderId);
        assertThat(events.get(0).payload()).isInstanceOf(OrderCreatedEvent.class);
        assertThat(events.get(0).eventId()).isEqualTo(event.getEventId());
        log.info("R2DBC_PG_IT_ROUNDTRIP=events:" + events.size());
    }

    /**
     * 验证<code>eventStore.read("Invoice", orderId)</code> 的大小为 <code>1</code>。
     */
    @Test
    void versionRangeAndAggregateTypeIsolationShouldFollowCoreContractOnPostgres() {
        TestAggregateRootId orderId = new TestAggregateRootId("order-pg-shared");
        eventStore.append(ORDER_TYPE, orderId, Arrays.<DomainEvent<?>>asList(
                new OrderCreatedEvent(orderId), new OrderCreatedEvent(orderId), new OrderCreatedEvent(orderId)), 0);
        eventStore.append("Invoice", orderId, Collections.singletonList(new OrderCreatedEvent(orderId)), 0);

        assertThat(eventStore.read(ORDER_TYPE, orderId)).extracting(StoredEvent::version)
                .containsExactly(1L, 2L, 3L);
        assertThat(eventStore.read(ORDER_TYPE, orderId, 1, 2))
                .extracting(StoredEvent::version).containsExactly(1L, 2L);
        assertThat(eventStore.read("Invoice", orderId)).hasSize(1);
        log.info("R2DBC_PG_IT_RANGE_AND_ISOLATION=ok");
    }

    /**
     * 在测试框架中执行 <code>eventStore.append()</code>、<code>eventStore.readAll()</code>，验证该场景。
     */
    @Test
    void readAllShouldPreserveGlobalPositionOrderOnPostgres() {
        eventStore.append(ORDER_TYPE, new TestAggregateRootId("order-pg-a"),
                Collections.singletonList(new OrderCreatedEvent(new TestAggregateRootId("order-pg-a"))), 0);
        eventStore.append(ORDER_TYPE, new TestAggregateRootId("order-pg-b"),
                Collections.singletonList(new OrderCreatedEvent(new TestAggregateRootId("order-pg-b"))), 0);

        List<StoredEvent> events = eventStore.readAll(1, 10);
        assertThat(events).extracting(StoredEvent::position).containsExactly(1L, 2L);
        log.info("R2DBC_PG_IT_GLOBAL_ORDER=positions:1,2");
    }

    /** 验证<code>eventStore.append(ORDER_TYPE, orderId, ImmutableList.of(new OrderCreatedEvent(orderId)), 0L)</code> 抛出 <code>AggregateVersionConflictException.class</code>，<code>conflict.expectedVersion()</code> 等于 <code>0L</code>，<code>eventStore.read(ORDER_TYPE, orderId)</code> 的大小为 <code>1</code>。 */
    @Test
    void appendWithStaleVersionShouldRejectOnPostgres() {
        TestAggregateRootId orderId = new TestAggregateRootId("order-pg-conflict");
        eventStore.append(ORDER_TYPE, orderId, Collections.singletonList(new OrderCreatedEvent(orderId)), 0);

        assertThatThrownBy(() -> eventStore.append(ORDER_TYPE, orderId,
                Collections.singletonList(new OrderCreatedEvent(orderId)), 0))
                .isInstanceOf(AggregateVersionConflictException.class)
                .satisfies(error -> {
                    AggregateVersionConflictException conflict = (AggregateVersionConflictException) error;
                    assertThat(conflict.expectedVersion()).isEqualTo(0L);
                    assertThat(conflict.actualVersion()).isEqualTo(1L);
                });
        assertThat(eventStore.read(ORDER_TYPE, orderId)).hasSize(1);
        log.info("R2DBC_PG_IT_CONFLICT=expected:0,actual:1");
    }

    /**
     * 测试专用聚合根标识，供仓储、事件序列化或命令路由构造独立的聚合实例。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class TestAggregateRootId implements AggregateRootId {
        /** 保存 <code>"R2dbcPgOrder"</code>，供 <code>TestAggregateRootId</code> 的处理流程复用。 */
        private static final String TYPE_NAME = "R2dbcPgOrder";
        /**
         * 测试聚合注册和反序列化所用的实体类型标识。
         */
        private static final EntityType TYPE = new StringEntityType(TYPE_NAME);
        /**
         * 用于组成测试标识的原始值。
         */
        private final String value;

        /**
         * 以给定状态构造 <code>TestAggregateRootId</code> 测试对象。
         *
         * @param value 用于组成测试标识的原始值
         */
        TestAggregateRootId(String value) {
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
         * @return 实际返回<code>value</code>，供调用方取得当前值
         */
        @Override
        public String asString() {
            return value;
        }

        /**
         * 返回带类型前缀的标识字符串。
         *
         * <p>测试夹具会调用 <code>TYPE.asString()</code>。</p>
         *
         * @return 实际返回<code>TYPE.asString() + ":" + value</code>
         */
        @Override
        public String asTypedString() {
            return TYPE_NAME + ":" + value;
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
            TestAggregateRootId other = (TestAggregateRootId) obj;
            return Objects.equals(this.value, other.value);
        }

        /**
         * 计算与对象相等条件一致的哈希值。
         *
         * @return 由参与相等比较的状态计算出的哈希值
         */
        @Override
        public int hashCode() {
            return value.hashCode();
        }
    }

    /**
     * 表示订单创建的测试领域事件，供断言验证事件处理链。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderCreatedEvent extends DomainEvent<TestAggregateRootId> {
        /**
         * 使用 <code>super()</code> 初始化 <code>OrderCreatedEvent</code> 测试夹具。
         */
        OrderCreatedEvent() {
            super();
        }

        /**
         * 使用 <code>super()</code> 初始化 <code>OrderCreatedEvent</code> 测试夹具。
         *
         * @param orderId 测试中要定位的订单标识
         */
        OrderCreatedEvent(TestAggregateRootId orderId) {
            super(new EntityIdPath(orderId));
        }
    }
}
