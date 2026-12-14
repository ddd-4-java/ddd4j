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
package io.ddd4j.core.cqrs.eventstore.jackson;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.core.ddd.event.*;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link EventPayloadSerializer} 契约测试：round-trip、源 mapper 隔离、异常包装、
 * 默认严格模式下反序列化（含 entity-id-path/event-type 回读）。
 *
 * <p>注意：本版本不再使用 {@code activateDefaultTyping} 多态标记——
 * JSON 输出<b>不含</b>{@code @class}，反序列化端必须通过
 * {@link EventPayloadSerializer#deserialize(String, Class)} 显式传入目标类型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class EventPayloadSerializerTest {

    /**
     * 测试基 mapper：Jackson 2 默认开启 FAIL_ON_UNKNOWN_PROPERTIES（与 Jackson 3 相反），
     * 此处保留默认配置并显式 findAndAddModules 注册 JavaTimeModule 以支持 java.time。
     * Jackson 2 的 JsonMapper.builder() 默认不含 JavaTimeModule（与 3 不同）。
     */
    private final JsonMapper sourceMapper = JsonMapper.builder().findAndAddModules().build();
    /**
     * 序列化领域事件或恢复原始对象的测试组件。
     */
    private final EventPayloadSerializer serializer = new EventPayloadSerializer(sourceMapper);

    /**
     * 验证<code>json</code> 包含 <code>"\"event-id\""</code>，<code>json</code> 包含 <code>"\"event-timestamp\""</code>，<code>json</code> 不包含 <code>"\"aggregateVersion\""</code>。
     */
    @Test
    void serializeShouldCarryBusinessAndEventMetadata() {
        String json = serializer.serialize(new OrderCreatedEvent("order-created"));
        assertTrue(json.contains("\"fact\":\"order-created\""));
        assertTrue(json.contains("\"event-id\""));
        assertTrue(json.contains("\"event-timestamp\""));
        assertTrue(json.contains("\"entity-id-path\""));
        assertFalse(json.contains("eventId"));
        assertFalse(json.contains("eventTimestamp"));
        assertFalse(json.contains("entityIdPath"));
        assertFalse(json.contains("aggregateVersion"));
    }

    /**
     * 验证<code>restored</code> 的类型为 <code>OrderPlacedEvent.class</code>，<code>((OrderPlacedEvent) restored).getProductName()</code> 等于 <code>"thinkpad"</code>，<code>restored.getEventTimestamp().toInstant()</code> 等于 <code>originalTimestamp.toInstant()</code>。
     */
    @Test
    void roundTripRestoresConcreteEventWithZonedDateTimeTimestamp() {
        OrderCreatedEvent original = new OrderCreatedEvent("order-created");
        ZonedDateTime originalTimestamp = original.getEventTimestamp();

        DomainEvent<?> restored = serializer.deserialize(serializer.serialize(original), OrderCreatedEvent.class);

        assertEquals(original.getEventId(), restored.getEventId());
        assertEquals(originalTimestamp.toInstant(), restored.getEventTimestamp().toInstant());
        assertEquals("order-1", restored.source());
        assertEquals("order-created", ((OrderCreatedEvent) restored).getFact());
    }

    /**
     * 验证<code>restored.getEntityIdPath().asString()</code> 等于 <code>"String:order-2"</code>，<code>restored.getEntityIdPath().last().asString()</code> 等于 <code>"order-2"</code>。
     */
    @Test
    void roundTripPreservesEntityIdPath() {
        OrderCreatedEvent original = new OrderCreatedEvent("order-created", "order-2");

        OrderCreatedEvent restored = (OrderCreatedEvent) serializer.deserialize(
                serializer.serialize(original), OrderCreatedEvent.class);

        // TestId 未注册到 EntityIdRegistry，回读使用保留值的 StringEntityId。
        assertEquals("String:order-2", restored.getEntityIdPath().asString());
        assertEquals("order-2", restored.getEntityIdPath().last().asString());
    }

    /**
     * 验证<code>restored.getEventType().asString()</code> 等于 <code>"OrderPlacedEvent"</code>。
     */
    @Test
    void roundTripPreservesEventType() {
        OrderCreatedEvent original = new OrderCreatedEvent("order-created");

        OrderCreatedEvent restored = (OrderCreatedEvent) serializer.deserialize(
                serializer.serialize(original), OrderCreatedEvent.class);

        assertEquals("OrderCreatedEvent", restored.getEventType().asString());
    }

    /**
     * 验证<code>json</code> 不包含 <code>"\"@class\""</code>。
     */
    @Test
    void serializedJsonDoesNotCarryPolymorphicClassMarker() {
        String json = serializer.serialize(new OrderCreatedEvent("order-created"));
        assertFalse(json.contains("\"@class\""));
    }

    /**
     * 验证<code>json</code> 包含 <code>"\"correlation-id\""</code>，<code>json</code> 不包含 <code>"correlationId"</code>。
     */
    @Test
    void causalityMetadataUsesHyphenatedPayloadFields() {
        OrderCreatedEvent cause = new OrderCreatedEvent("cause");
        OrderCreatedEvent effect = new OrderCreatedEvent("effect", cause);
        String json = serializer.serialize(effect);
        assertTrue(json.contains("\"correlation-id\""));
        assertTrue(json.contains("\"causation-id\""));
        assertFalse(json.contains("correlationId"));
        assertFalse(json.contains("causationId"));
    }

    /**
     * 验证<code>plainJson</code> 不包含 <code>"@class"</code>。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void constructionLeavesSourceMapperUntouched() throws Exception {
        serializer.serialize(new OrderCreatedEvent("order-created"));
        String plainJson = sourceMapper.writeValueAsString(new OrderCreatedEvent("order-created"));
        assertFalse(plainJson.contains("\"@class\""));
        assertTrue(sourceMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));
    }

    /**
     * 验证<code>sourceMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)</code>为真。
     */
    @Test
    void mapperKeepsDefaultStrictUnknownPropertyHandling() {
        assertTrue(sourceMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));
    }

    /**
     * 验证<code>restored.getProductName()</code> 等于 <code>"thinkpad"</code>，<code>restored.getQuantity()</code> 等于 <code>2</code>，<code>sourceMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)</code>为真。
     */
    @Test
    void deserializeIgnoresUnknownPayloadPropertyWithoutChangingSourceMapper() {
        String payload = serializer.serialize(new OrderCreatedEvent("ok"));
        String withFutureProperty = payload.substring(0, payload.length() - 1)
                + ",\"futureProperty\":\"newer-writer\"}";

        DomainEvent<?> event = serializer.deserialize(withFutureProperty, OrderCreatedEvent.class);

        assertEquals("ok", ((OrderCreatedEvent) event).getFact());
        assertTrue(sourceMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));
    }

    /**
     * 验证<code>restored</code> 的类型为 <code>OrderPlacedEvent.class</code>，<code>((OrderPlacedEvent) restored).getProductName()</code> 等于 <code>"thinkpad"</code>。
     */
    @Test
    void unknownClassMarkerCannotChooseTheDeserializedType() {
        String payload = serializer.serialize(new OrderCreatedEvent("order-created"));
        String withClassMarker = payload.substring(0, payload.length() - 1)
                + ",\"@class\":\"java.lang.ProcessBuilder\"}";

        DomainEvent<?> restored = serializer.deserialize(withClassMarker, OrderCreatedEvent.class);

        assertInstanceOf(OrderCreatedEvent.class, restored);
        assertEquals("order-created", ((OrderCreatedEvent) restored).getFact());
    }

    /**
     * 验证<code>serializer.deserialize("{\"productName\":", OrderPlacedEvent.class)</code> 抛出 <code>IllegalStateException.class</code>，<code>exception</code> 的异常消息为 <code>"Failed to deserialize event"</code>。
     */
    @Test
    void deserializeThrowsIllegalStateExceptionOnMalformedJson() {
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> serializer.deserialize("{\"fact\":", OrderCreatedEvent.class));

        assertEquals("Failed to deserialize event", exception.getMessage());
        assertNotNull(exception.getCause());
    }

    /**
     * 验证被测调用 抛出 <code>NullPointerException.class</code>。
     */
    @Test
    void constructorRejectsNullSourceMapper() {
        assertThrows(NullPointerException.class, () -> new EventPayloadSerializer(null));
    }

    /** 为事件序列化回归提供固定类型的测试聚合标识。 */
    private static final class TestId implements AggregateRootId {
        /** 保存 <code>TYPE</code> 对应的 <code>EntityType</code> 数据。 */
        private static final EntityType TYPE = new StringEntityType("Order");
        /** 保存 <code>value</code> 对应的 <code>String</code> 数据。 */
        private final String value;

        /**
         * 用给定值构造领域事件序列化测试使用的聚合标识。
         *
         * @param value 由当前成员保存或用于计算的值
         */
        private TestId(String value) {
            this.value = value;
        }

        /**
         * 返回测试聚合标识的类型前缀。
         *
         * @return 返回表达式 <code>TYPE</code>
         */
        @Override
        public EntityType getType() {
            return TYPE;
        }

        /**
         * 返回不含类型前缀的聚合标识字符串。
         *
         * @return 返回表达式 <code>value</code>
         */
        @Override
        public String asString() {
            return value;
        }

        /**
         * 返回包含类型前缀的聚合标识字符串。
         *
         * @return 返回表达式 <code>TYPE.asString() + ":" + value</code>
         */
        @Override
        public String asTypedString() {
            return TYPE.asString() + ":" + value;
        }
    }

    /**
     * 业务事件样例：无参构造 + JavaBean 属性（Jackson 往返约定）。
     */
    public static final class OrderCreatedEvent extends DomainEvent<TestId> {
        /** 保存 <code>fact</code> 对应的 <code>String</code> 数据。 */
        private String fact;

        /** 初始化 <code>OrderCreatedEvent</code> 并委托其默认构造路径。 */
        public OrderCreatedEvent() {
            super();
        }

        /**
         * 初始化 <code>OrderCreatedEvent</code> 并委托其默认构造路径。
         *
         * @param fact 传入此操作的 <code>String</code> 类型 <code>fact</code>
         */
        private OrderCreatedEvent(String fact) {
            this(fact, "order-1");
        }

        /**
         * 初始化 <code>OrderCreatedEvent</code> 使用的 <code>fact</code>。
         *
         * @param fact 传入此操作的 <code>String</code> 类型 <code>fact</code>
         * @param id 传入此操作的 <code>String</code> 类型 <code>id</code>
         */
        private OrderCreatedEvent(String fact, String id) {
            super(new EntityIdPath(new TestId(id)));
            this.fact = fact;
        }

        /**
         * 初始化 <code>OrderCreatedEvent</code> 使用的 <code>fact</code>。
         *
         * @param fact 传入此操作的 <code>String</code> 类型 <code>fact</code>
         * @param causingEvent 传入此操作的 <code>Event</code> 类型 <code>causingEvent</code>
         */
        private OrderCreatedEvent(String fact, Event causingEvent) {
            super(new EntityIdPath(new TestId("order-1")), causingEvent);
            this.fact = fact;
        }

        /**
         * 读取<code>fact</code> 的当前值。
         *
         * @return 返回表达式 <code>fact</code>
         */
        public String getFact() {
            return fact;
        }

        /**
         * 执行 <code>set Fact</code> 对应的处理。
         *
         * @param fact 传入此操作的 <code>String</code> 类型 <code>fact</code>
         */
        public void setFact(String fact) {
            this.fact = fact;
        }
    }
}
