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
package io.ddd4j.core.cqrs.eventstore;

import io.ddd4j.core.ddd.event.*;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 事件重放因果保留行为测试。
 *
 * <p>对应 OpenSpec change {@code promote-causality-to-broker-headers}，
 * 派生自家族规格 Requirement: Replay preserves causality：
 * 重放或补偿触发的派生事件 MUST 保留原 correlationId，并以重放源事件为 causationId。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class ReplayCausalityPreservedMustTest {

    /**
     * 验证<code>replayDerived.getCorrelationId().asString()</code> 等于 <code>second.getCorrelationId().asString()</code>，<code>replayDerived.getCausationId().asString()</code> 等于 <code>replayedSource.getEventId().asString()</code>，<code>replayedStored.causationId().asString()</code> 等于 <code>second.getCausationId().asString()</code>。
     */
    @Test
    void derivedEventMustPreserveOriginalCorrelationAndPointToReplaySource() {
        InMemoryEventStore store = new InMemoryEventStore();
        TestAggregateRootId aggregateId = new TestAggregateRootId("order-001");

        // 原始链路：根事件 → 派生事件（correlationId = 根事件 eventId）
        RootEvent original = new RootEvent(aggregateId);
        store.append("Order", aggregateId, Collections.<DomainEvent<?>>singletonList(original), 0);
        DerivedEvent second = new DerivedEvent(aggregateId, original);
        store.append("Order", aggregateId, Collections.<DomainEvent<?>>singletonList(second), 1);

        // 重放：从事件存储读回派生事件作为触发源
        StoredEvent replayedStored = store.read("Order", aggregateId).get(1);
        DomainEvent<?> replayedSource = replayedStored.payload();

        // 重放触发的新派生事件
        DerivedEvent replayDerived = new DerivedEvent(aggregateId, replayedSource);

        assertEquals(second.getCorrelationId().asString(),
                replayDerived.getCorrelationId().asString(),
                "重放派生事件必须保留原 correlationId");
        assertEquals(replayedSource.getEventId().asString(),
                replayDerived.getCausationId().asString(),
                "重放派生事件的 causationId 必须指向重放源事件");
        assertEquals(second.getCorrelationId().asString(),
                replayedStored.correlationId().asString(),
                "事件存储持久化的因果快照必须保留 correlationId");
        assertEquals(second.getCausationId().asString(),
                replayedStored.causationId().asString(),
                "事件存储持久化的因果快照必须保留 causationId");
    }

    /**
     * 验证<code>derived.getCorrelationId().asString()</code> 等于 <code>source.getEventId().asString()</code>，<code>derived.getCausationId().asString()</code> 等于 <code>source.getEventId().asString()</code>。
     */
    @Test
    void derivedEventWithoutCausalSourceMustFallBackToSourceEventId() {
        InMemoryEventStore store = new InMemoryEventStore();
        TestAggregateRootId aggregateId = new TestAggregateRootId("order-002");

        // 重放源本身没有 correlationId
        RootEvent source = new RootEvent(aggregateId);
        store.append("Order", aggregateId, Collections.<DomainEvent<?>>singletonList(source), 0);
        DomainEvent<?> replayedSource = store.read("Order", aggregateId).get(0).payload();

        DerivedEvent derived = new DerivedEvent(aggregateId, replayedSource);

        assertEquals(source.getEventId().asString(),
                derived.getCorrelationId().asString(),
                "触发源无 correlationId 时以触发源 eventId 兜底为 correlationId");
        assertEquals(source.getEventId().asString(), derived.getCausationId().asString());
    }

    // ========================= 测试辅助类 =========================

    /**
     * 测试用聚合根标识。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestAggregateRootId implements AggregateRootId {

        /**
         * 组成测试标识的原始值。
         */
        private final String value;

        /**
         * 设置 <code>value</code>，用于构造 <code>TestAggregateRootId</code> 测试实例。
         *
         * @param value 组成测试标识的原始值
         */
        private TestAggregateRootId(String value) {
            this.value = Objects.requireNonNull(value, "value must not be null");
        }

        /**
         * 返回当前值或标识公开的类型。
         *
         * @return 此操作产生的<code>EntityType</code>结果
         */
        @Override
        public EntityType getType() {
            return new StringEntityType("Order");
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
         * @return 实际返回<code>"Order:" + value</code>，供调用方取得当前值
         */
        @Override
        public String asTypedString() {
            return "Order:" + value;
        }
    }

    /**
     * 无因果源的根事件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class RootEvent extends DomainEvent<TestAggregateRootId> {

        /**
         * 使用 <code>super()</code> 初始化 <code>RootEvent</code> 测试夹具。
         *
         * @param aggregateId 用于定位被测聚合的标识
         */
        private RootEvent(TestAggregateRootId aggregateId) {
            super(new EntityIdPath(aggregateId));
        }
    }

    /**
     * 由前置事件触发的派生事件（respondTo 构造语义）。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class DerivedEvent extends DomainEvent<TestAggregateRootId> {

        /**
         * 使用 <code>super()</code> 初始化 <code>DerivedEvent</code> 测试夹具。
         *
         * @param aggregateId 用于定位被测聚合的标识
         * @param respondTo   用于初始化 <code>DerivedEvent</code> 的 <code>DomainEvent&lt;?&gt;</code> 值
         */
        private DerivedEvent(TestAggregateRootId aggregateId, DomainEvent<?> respondTo) {
            super(new EntityIdPath(new StringEntityId(aggregateId.asString())), respondTo);
        }
    }
}
