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
package io.ddd4j.core.ddd.repository;

import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.event.StringEntityId;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.kit.lang.MappingKit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 仓储注册表的聚合、查询、上下文优先级及清理契约测试。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class RepositoryRegistryTest {

    /**
     * 用于比较线程作用域与全局服务解析优先级的仓储。
     */
    private StubOrderRepository globalRepo;
    /**
     * 用来验证请求级覆盖优先于全局注册的仓储。
     */
    private StubOrderRepository threadRepo;

    /**
     * 测试执行前执行 <code>BaseContext.clear()</code>、<code>ThreadContext.clear()</code>、<code>RepositoryRegistry.unregister()</code>、<code>RepositoryRegistry.unregisterQuery()</code> 完成资源准备。
     */
    @BeforeEach
    void setUp() {
        BaseContext.clear();
        ThreadContext.clear();
        RepositoryRegistry.unregister(Order.class);
        RepositoryRegistry.unregister(TestAggregate.class);
        RepositoryRegistry.unregisterQuery(OrderQuery.class);
        globalRepo = new StubOrderRepository("global");
        threadRepo = new StubOrderRepository("thread");
    }

    /**
     * 测试结束后执行 <code>BaseContext.clear()</code>、<code>ThreadContext.clear()</code>、<code>RepositoryRegistry.unregister()</code>、<code>RepositoryRegistry.unregisterQuery()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void tearDown() {
        BaseContext.clear();
        ThreadContext.clear();
        RepositoryRegistry.unregister(Order.class);
        RepositoryRegistry.unregister(TestAggregate.class);
        RepositoryRegistry.unregisterQuery(OrderQuery.class);
    }

    /**
     * 拒绝有歧义的默认查询并保留原注册结果。
     */
    @Test
    void rejectsAmbiguousDefaultWithoutReplacingExistingQuery() {
        RepositoryRegistry.registerMappings(Order.class, OrderRow.class, OrderQuery.class);
        assertThatThrownBy(() -> RepositoryRegistry.registerMappings(
                Order.class, OrderRow.class, OtherOrderQuery.class))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("registerDefaultQuery");
        assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Order.class)).isEqualTo(OrderQuery.class);
    }

    /**
     * 显式指定的默认查询不受注册顺序影响。
     */
    @Test
    void explicitDefaultSurvivesEitherRegistrationOrder() {
        RepositoryRegistry.registerDefaultQuery(Order.class, OrderQuery.class);
        try {
            RepositoryRegistry.registerMappings(Order.class, OrderRow.class, OtherOrderQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Order.class)).isEqualTo(OrderQuery.class);
            RepositoryRegistry.registerMappings(Order.class, OrderRow.class, OrderQuery.class);
            RepositoryRegistry.registerMappings(Order.class, OrderRow.class, OtherOrderQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Order.class)).isEqualTo(OrderQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", OrderQuery.class)).isEqualTo(Order.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", OtherOrderQuery.class)).isEqualTo(Order.class);
        } finally {
            RepositoryRegistry.clear();
        }
    }

    /**
     * 备用查询不覆盖默认仓储和持久化类型映射。
     */
    @Test
    void alternateQueryDoesNotReplaceDefaultRepositoryOrPersistenceType() {
        RepositoryRegistry.registerDefaultQuery(Order.class, OrderQuery.class);
        try {
            RepositoryRegistry.register(Order.class, OrderRow.class, OrderQuery.class, globalRepo);
            RepositoryRegistry.register(Order.class, OtherRow.class, OtherOrderQuery.class, threadRepo);
            assertThat(RepositoryRegistry.repository(Order.class)).isSameAs(globalRepo);
            assertThat(RepositoryRegistry.repositoryForQuery(OrderQuery.class)).isSameAs(globalRepo);
            assertThat(RepositoryRegistry.repositoryForQuery(OtherOrderQuery.class)).isSameAs(threadRepo);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", Order.class)).isEqualTo(OrderRow.class);
        } finally {
            RepositoryRegistry.clear();
        }
        assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Order.class)).isNull();
        assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", OtherOrderQuery.class)).isNull();
    }

    /**
     * 跨多层泛型继承解析实际查询类型。
     */
    @Test
    void resolvesQueryAcrossGenericRepositoryLevels() {
        OrderQueries repository = new OrderQueries();
        assertThat(repository.resolveModelClass()).isEqualTo(Order.class);
        assertThat(repository.resolvePersistenceObjectClass()).isEqualTo(OrderRow.class);
        assertThat(repository.resolveQueryClass()).isEqualTo(OrderQuery.class);
        assertThat(repository.resolveIdClass()).isEqualTo(String.class);
    }

    /**
     * 注册时立即拒绝缺少查询类型的仓储。
     */
    @Test
    void missingQueryTypeFailsAtRegistration() {
        assertThatThrownBy(Intermediate::new)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(Intermediate.class.getName());
    }

    /**
     * 通用查询基类不会占用业务查询索引。
     */
    @Test
    void genericQueryBaseIsNeverRegisteredAsABusinessQuery() {
        CrudOnly repository = new CrudOnly();
        assertThat(repository.resolveQueryClass()).isEqualTo(Query.class);
        repository.registerToRegistry();
        assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Query.class)).isNull();
        assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(Query.class))
                .isInstanceOf(BizRuntimeException.class);
    }

    /**
     * 仅按模型注册时建立行映射并保留查询索引。
     */
    @Test
    void modelOnlyRegistrationMapsRowWithoutClaimingAnyQuery() {
        RepositoryRegistry.register(Order.class, OrderRow.class, null, globalRepo);
        assertThat(RepositoryRegistry.repository(Order.class)).isSameAs(globalRepo);
        assertThat(MappingKit.<String, Class<?>>get("MODEL_NAME", "order")).isEqualTo(Order.class);
        assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", Order.class)).isEqualTo(OrderRow.class);
        assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", OrderRow.class)).isEqualTo(Order.class);
        assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(OrderQuery.class))
                .isInstanceOf(BizRuntimeException.class);
    }

    /**
     * 嵌套作用域异常退出时先恢复外层查询，最外层退出时移除局部仓储。
     */
    @Test
    void failedNestedScopeRestoresOuterQueryAndThenRemovesLocalRepository() {
        RepositoryRegistry.withRepository(Order.class, globalRepo, () -> {
            assertThatThrownBy(() -> RepositoryRegistry.withRepository(Order.class, threadRepo, () -> {
                assertThat(new OrderQuery().repository()).isSameAs(threadRepo);
                throw new IllegalStateException("rollback");
            })).isInstanceOf(IllegalStateException.class).hasMessage("rollback");
            assertThat(new OrderQuery().repository()).isSameAs(globalRepo);
            return true;
        });
        assertThatThrownBy(() -> RepositoryRegistry.repository(Order.class)).isInstanceOf(BizRuntimeException.class);
        assertThatThrownBy(() -> new OrderQuery().repository()).isInstanceOf(BizRuntimeException.class);
    }

    /**
     * 查询优先使用事务范围的模型仓储并在结束后恢复显式绑定。
     */
    @Test
    void queryUsesTransactionScopedModelRepositoryAndRestoresExplicitBinding() {
        RepositoryRegistry.register(Order.class, OrderQuery.class, globalRepo);
        RepositoryRegistry.withRepository(Order.class, threadRepo, () -> {
            assertThat(RepositoryRegistry.repositoryForQuery(OrderQuery.class)).isSameAs(threadRepo);
            return true;
        });
        assertThat(RepositoryRegistry.repositoryForQuery(OrderQuery.class)).isSameAs(globalRepo);
    }

    /**
     * 验证<code>RepositoryRegistry.key(Order.class)</code> 等于 <code>"ddd4j.repository." + Order.class.getName()</code>。
     */
    @Test
    void key_shouldUsePrefixWithClassName() {
        assertThat(RepositoryRegistry.key(Order.class))
                .isEqualTo("ddd4j.repository." + Order.class.getName());
    }

    /**
     * 验证<code>resolved</code> 指向同一实例 <code>globalRepo</code>。
     */
    @Test
    void register_and_repository_shouldReturnSameInstance() {
        RepositoryRegistry.register(Order.class, globalRepo);

        Repository<Order, ?> resolved = RepositoryRegistry.repository(Order.class);

        assertThat(resolved).isSameAs(globalRepo);
    }

    /**
     * 验证<code>RepositoryRegistry.repository(Order.class)</code> 抛出 <code>BizRuntimeException.class</code>。
     */
    @Test
    void repository_shouldThrowBizRuntimeExceptionWhenNotRegistered() {
        assertThatThrownBy(() -> RepositoryRegistry.repository(Order.class))
                .isInstanceOf(BizRuntimeException.class)
                .hasMessageContaining("Repository not found for aggregate Order")
                .hasMessageContaining("Register it via RepositoryRegistry.register(Order, repository)");
    }

    /**
     * 验证<code>RepositoryRegistry.repositoryForQuery(OrderQuery.class)</code> 抛出 <code>BizRuntimeException.class</code>。
     */
    @Test
    void repositoryForQuery_shouldThrowWhenNotRegistered() {
        assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(OrderQuery.class))
                .isInstanceOf(BizRuntimeException.class)
                .hasMessageContaining("Repository not found for query OrderQuery")
                .hasMessageContaining("Register it via RepositoryRegistry.register(modelClass, OrderQuery, repository)");
    }

    /**
     * 验证<code>RepositoryRegistry.repository(Order.class)</code> 指向同一实例 <code>globalRepo</code>，<code>RepositoryRegistry.repositoryForQuery(OrderQuery.class)</code> 指向同一实例 <code>globalRepo</code>。
     */
    @Test
    void registerWithQuery_shouldResolveBothAggregateAndQuery() {
        RepositoryRegistry.register(Order.class, OrderQuery.class, globalRepo);

        assertThat(RepositoryRegistry.repository(Order.class)).isSameAs(globalRepo);
        assertThat(RepositoryRegistry.repositoryForQuery(OrderQuery.class)).isSameAs(globalRepo);
    }

    /**
     * 验证<code>resolved</code> 指向同一实例 <code>threadRepo</code>。
     */
    @Test
    void threadContext_shouldOverrideBaseContext() {
        RepositoryRegistry.register(Order.class, globalRepo);
        ThreadContext.inject(RepositoryRegistry.key(Order.class), Repository.class, threadRepo);

        Repository<Order, ?> resolved = RepositoryRegistry.repository(Order.class);

        assertThat(resolved).isSameAs(threadRepo);
    }

    /**
     * 验证<code>RepositoryRegistry.repository(Order.class)</code> 指向同一实例 <code>globalRepo</code>，<code>RepositoryRegistry.repository(Order.class)</code> 抛出 <code>BizRuntimeException.class</code>。
     */
    @Test
    void unregister_shouldRemoveFromContextAndStaticMap() {
        RepositoryRegistry.register(Order.class, globalRepo);
        assertThat(RepositoryRegistry.repository(Order.class)).isSameAs(globalRepo);

        RepositoryRegistry.unregister(Order.class);

        assertThatThrownBy(() -> RepositoryRegistry.repository(Order.class))
                .isInstanceOf(BizRuntimeException.class);
    }

    /**
     * 验证<code>RepositoryRegistry.repositoryForQuery(OrderQuery.class)</code> 指向同一实例 <code>globalRepo</code>，<code>RepositoryRegistry.repositoryForQuery(OrderQuery.class)</code> 抛出 <code>BizRuntimeException.class</code>。
     */
    @Test
    void unregisterQuery_shouldRemoveQueryMapping() {
        RepositoryRegistry.register(Order.class, OrderQuery.class, globalRepo);
        assertThat(RepositoryRegistry.repositoryForQuery(OrderQuery.class)).isSameAs(globalRepo);

        RepositoryRegistry.unregisterQuery(OrderQuery.class);

        assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(OrderQuery.class))
                .isInstanceOf(BizRuntimeException.class);
    }

    /**
     * 验证<code>RepositoryRegistry.repository(Order.class)</code> 指向同一实例 <code>globalRepo</code>，<code>RepositoryRegistry.repositoryForQuery(OrderQuery.class)</code> 指向同一实例 <code>globalRepo</code>，<code>RepositoryRegistry.repositoryForQuery(OrderQuery.class)</code> 抛出 <code>BizRuntimeException.class</code>。
     */
    @Test
    void clear_shouldRemoveAllRegistrations() {
        RepositoryRegistry.register(Order.class, OrderQuery.class, globalRepo);
        assertThat(RepositoryRegistry.repository(Order.class)).isSameAs(globalRepo);
        assertThat(RepositoryRegistry.repositoryForQuery(OrderQuery.class)).isSameAs(globalRepo);

        RepositoryRegistry.clear();

        assertThatThrownBy(() -> RepositoryRegistry.repository(Order.class))
                .isInstanceOf(BizRuntimeException.class);
        assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(OrderQuery.class))
                .isInstanceOf(BizRuntimeException.class);
    }

    /**
     * 验证<code>RepositoryRegistry.repository(Order.class)</code> 指向同一实例 <code>threadRepo</code>，<code>RepositoryRegistry.repository(Order.class)</code> 指向同一实例 <code>globalRepo</code>。
     */
    @Test
    void repository_shouldFallbackToBaseContextAfterThreadRemoved() {
        RepositoryRegistry.register(Order.class, globalRepo);
        ThreadContext.inject(RepositoryRegistry.key(Order.class), Repository.class, threadRepo);
        assertThat(RepositoryRegistry.repository(Order.class)).isSameAs(threadRepo);

        ThreadContext.clear();

        assertThat(RepositoryRegistry.repository(Order.class)).isSameAs(globalRepo);
    }

    /**
     * 验证<code>RepositoryRegistry.repository(TestAggregate.class)</code> 与…为同一实例 <code>repository</code>，<code>RepositoryRegistry.repository(TestAggregate.class).findById(aggregate.id()).get()</code> 等于 <code>aggregate</code>，<code>RepositoryRegistry.repository(TestAggregate.class)</code> 抛出 <code>BizRuntimeException.class</code>。
     */
    @Test
    void shouldRegisterResolveAndUnregisterRepository() {
        InMemoryRepository repository = new InMemoryRepository();
        RepositoryRegistry.register(TestAggregate.class, repository);
        assertSame(repository, RepositoryRegistry.repository(TestAggregate.class));
        TestAggregate aggregate = new TestAggregate(new StringEntityId("a-1"));
        repository.save(aggregate);
        assertEquals(aggregate, RepositoryRegistry.repository(TestAggregate.class).findById(aggregate.id()).get());
        RepositoryRegistry.unregister(TestAggregate.class);
        assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repository(TestAggregate.class));
    }

    /**
     * 同一订单模型的另一种查询，验证注册顺序不影响默认查询。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OtherOrderQuery extends Query<Order> {
    }

    /**
     * 备用持久化类型，用于检查重复注册不会覆盖已有映射。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class OtherRow {
    }

    /**
     * 保留查询泛型的仓储中间层，验证具体子类的类型解析。
     *
     * @param <Q> 由具体订单仓储指定的查询类型
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static class Intermediate<Q extends Query<Order>>
            extends AbstractAggregateRepository<Order, OrderRow, Q, String> {
        /**
         * 将持久化行恢复为业务聚合。
         *
         * @param row 本次读写使用的数据对象
         * @return 承载该行数据的聚合
         */
        @Override
        public Order toModel(OrderRow row) {
            return new Order(row.id);
        }

        /**
         * 复制聚合的业务属性以供仓储写入。
         *
         * @param order 提供本次业务属性的订单
         * @return 供当前仓储写入的行对象
         */
        @Override
        public OrderRow toPersistenceObject(Order order) {
            OrderRow row = new OrderRow();
            row.id = order.id();
            return row;
        }
    }

    /**
     * 将中间仓储的查询参数绑定到具体订单查询。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class OrderQueries extends Intermediate<OrderQuery> {
    }

    /**
     * 使用通用查询基类的仓储，验证注册时不会占用业务查询索引。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class CrudOnly extends Intermediate<Query<Order>> {
    }

    // ========================= Fixtures =========================

    /**
     * 默认订单仓储登记到持久化类型索引的行对象。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class OrderRow {
        /**
         * 当前测试记录的标识。
         */
        private String id;
    }

    /**
     * 供测试验证事件应用和持久化的聚合样本。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Order extends AggregateRoot<String> {
        /**
         * 标识当前测试对象的主键或事件标识。
         */
        private final String id;

        /**
         * 设置 <code>id</code>，用于构造 <code>Order</code> 测试实例。
         *
         * @param id 标识当前测试对象的主键或事件标识
         */
        Order(String id) {
            this.id = id;
        }

        /**
         * 读取<code>id</code> 字段。
         *
         * @return <code>id</code> 字段
         */
        @Override
        public String id() {
            return id;
        }
    }

    /**
     * 订单测试查询对象，供构造仓储检索条件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderQuery extends Query<Order> {
    }

    /**
     * 提供可控制的数据读写以验证仓储调用契约。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class StubOrderRepository implements Repository<Order, Serializable> {
        /**
         * 当前测试模型用于展示和断言的名称。
         */
        final String name;

        /**
         * 设置 <code>name</code>，用于构造 <code>StubOrderRepository</code> 测试实例。
         *
         * @param name 当前测试指定的对象或属性名称
         */
        StubOrderRepository(String name) {
            this.name = name;
        }

        /**
         * 通过 <code>Optional.of()</code> 取得当前测试需要的结果。
         *
         * @param id 当前要查找的测试记录标识
         * @return 当前测试使用的结果，取自 <code>Optional.of(new Order(String.valueOf(id)))</code>
         */
        @Override
        public Optional<Order> findById(Serializable id) {
            return Optional.of(new Order(String.valueOf(id)));
        }

        /**
         * 写入或更新给定的领域对象或存储记录。
         *
         * @param aggregate 待处理聚合根
         * @return 实际返回<code>aggregate</code>，供调用方取得当前值
         */
        @Override
        public Order save(Order aggregate) {
            return aggregate;
        }

        /**
         * 提供测试替身回调，调用时保持夹具状态。
         *
         * @param aggregate 待处理聚合根
         */
        @Override
        public void delete(Order aggregate) {
            // no-op
        }
    }

    /**
     * 测试专用聚合，供验证聚合标识和仓储或事件处理行为。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestAggregate extends AggregateRoot<StringEntityId> {
        /**
         * 标识当前测试对象的主键或事件标识。
         */
        private final StringEntityId id;

        /**
         * 设置 <code>id</code>，用于构造 <code>TestAggregate</code> 测试实例。
         *
         * @param id 标识当前测试对象的主键或事件标识
         */
        private TestAggregate(StringEntityId id) {
            this.id = id;
        }

        /**
         * 读取<code>id</code> 字段。
         *
         * @return <code>id</code> 字段
         */
        @Override
        public StringEntityId id() {
            return id;
        }
    }

    /**
     * 提供可控制的数据读写以验证仓储调用契约。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class InMemoryRepository implements Repository<TestAggregate, StringEntityId> {
        /**
         * 当前测试记录的属性值或批量输入集合。
         */
        private final Map<StringEntityId, TestAggregate> values = new HashMap<StringEntityId, TestAggregate>();

        /**
         * 通过 <code>Optional.ofNullable()</code> 取得当前测试需要的结果。
         *
         * @param id 当前要查找的测试记录标识
         * @return 当前测试使用的结果，取自 <code>Optional.ofNullable(values.get(id))</code>
         */
        @Override
        public Optional<TestAggregate> findById(StringEntityId id) {
            return Optional.ofNullable(values.get(id));
        }

        /**
         * 写入或更新给定的领域对象或存储记录。
         *
         * <p>测试夹具会调用 <code>values.put(aggregate.id(), aggregate)</code>、<code>aggregate.id()</code>。</p>
         *
         * @param aggregate 待处理聚合根
         * @return 实际返回<code>aggregate</code>
         */
        @Override
        public TestAggregate save(TestAggregate aggregate) {
            values.put(aggregate.id(), aggregate);
            return aggregate;
        }
    }
}
