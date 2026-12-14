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
package io.ddd4j.mq.integration;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.AggregateVersion;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityIdPath;
import io.ddd4j.core.ddd.event.EntityType;
import io.ddd4j.core.ddd.event.StringEntityType;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStore;
import io.ddd4j.mq.message.MessageHeaders;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

/**
 * 验证版本化集成事件与 Outbox 写入的元数据、持久化和脱敏契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class OutboxIntegrationEventWriterTest {

    /**
     * 作为领域事件来源的测试聚合标识。
     */
    private static final TestAggregateRootId ROOT = new TestAggregateRootId("order-1");
    /**
     * 核对序列化契约所用的 JSON 映射器。
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();

    /**
     * 写入事件时使用稳定的协议元数据和版本，避免暴露 Java 类型名。
     */
    @Test
    void shouldWriteVersionedEventWithStableMetadataInsteadOfJavaType() {
        MQOutboxStore store = Mockito.mock(MQOutboxStore.class);
        OutboxIntegrationEventWriter writer = new OutboxIntegrationEventWriter(store, MAPPER);
        IntegrationEventEnvelope envelope = envelope();
        Instant availableAt = Instant.parse("2026-12-02T10:00:00Z");

        PublishResult result = writer.append(envelope, "catalog.orders", availableAt);

        assertThat(result).isEqualTo(PublishResult.STORED_FOR_RETRY);
        ArgumentCaptor<MQOutboxRecord> captor = ArgumentCaptor.forClass(MQOutboxRecord.class);
        verify(store).append(captor.capture());
        MQOutboxRecord record = captor.getValue();
        assertThat(record.messageId()).isEqualTo(envelope.eventId());
        assertThat(record.destination()).isEqualTo("catalog.orders");
        assertThat(record.availableAt()).isEqualTo(availableAt);
        assertThat(record.headers())
                .containsEntry(MQDeliveryHeaders.CORRELATION_ID, envelope.correlationId())
                .containsEntry(MQDeliveryHeaders.CAUSATION_ID, envelope.causationId())
                .containsEntry(MessageHeaders.HEADER_TENANT_ID, "tenant-a")
                .containsEntry(IntegrationEventHeaders.EVENT_TYPE, "catalog.trade-order-placed")
                .containsEntry(IntegrationEventHeaders.SCHEMA_VERSION, "1")
                .containsEntry(IntegrationEventHeaders.AGGREGATE_VERSION, "7");
        assertThat(record.payload())
                .contains("catalog.trade-order-placed")
                .doesNotContain(TestDomainEvent.class.getName());
    }

    /**
     * 事件信封不可变、可经 JSON 传递并拒绝非法协议字段。
     *
     * @throws Exception 对事件信封进行 JSON 往返转换失败时
     */
    @Test
    void envelopeMustBeImmutableJsonPortableAndRejectInvalidContract() throws Exception {
        IntegrationEventEnvelope envelope = envelope();

        IntegrationEventEnvelope restored = MAPPER.readValue(MAPPER.writeValueAsString(envelope),
                IntegrationEventEnvelope.class);
        assertThat(restored).isEqualTo(envelope);
        assertThat(restored.eventType()).isEqualTo("catalog.trade-order-placed");
        assertThat(restored.schemaVersion()).isEqualTo(1);
        assertThat(restored.aggregateType()).isEqualTo("Order");
        assertThat(restored.aggregateId()).isEqualTo("order-1");
        assertThat(restored.aggregateVersion()).isEqualTo(7L);
        assertThat(restored.correlationId()).isEqualTo(envelope.correlationId());
        assertThat(restored.causationId()).isEqualTo(envelope.causationId());
        assertThat(restored.toString())
                .contains("catalog.trade-order-placed")
                .doesNotContain("A-1");

        ObjectNode mutable = (ObjectNode) restored.payload();
        mutable.put("orderNo", "changed");
        assertThat(restored.payload().path("orderNo").asText()).isEqualTo("A-1");

        assertThatThrownBy(() -> IntegrationEventEnvelope.builder()
                .fromDomainEvent(domainEvent())
                .eventType("catalog.trade-order-placed")
                .schemaVersion(0)
                .payload(MAPPER.createObjectNode())
                .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntegrationEventEnvelope.builder()
                .fromDomainEvent(domainEvent())
                .schemaVersion(1)
                .payload(MAPPER.createObjectNode())
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventType");
    }

    /**
     * 为领域事件构造可对外传输的消息信封。
     *
     * @return 包含事件标识和协议元数据的集成事件
     */
    private static IntegrationEventEnvelope envelope() {
        return IntegrationEventEnvelope.builder()
                .fromDomainEvent(domainEvent())
                .eventType("catalog.trade-order-placed")
                .schemaVersion(1)
                .tenantId("tenant-a")
                .payload(MAPPER.createObjectNode().put("orderNo", "A-1"))
                .build();
    }

    /**
     * 创建用于检查集成事件协议的领域事件。
     *
     * @return 带来源标识的领域事件
     */
    private static TestDomainEvent domainEvent() {
        TestDomainEvent parent = new TestDomainEvent(ROOT);
        TestDomainEvent event = new TestDomainEvent(ROOT, parent);
        event.setAggregateVersion(new AggregateVersion(7));
        return event;
    }

    /**
     * 带因果关系的测试领域事件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestDomainEvent extends DomainEvent<TestAggregateRootId> {
        /**
         * 将测试事件关联到来源聚合。
         *
         * @param root 事件的来源聚合标识
         */
        private TestDomainEvent(TestAggregateRootId root) {
            super(new EntityIdPath(root));
        }

        /**
         * 将测试事件关联到来源聚合。
         *
         * @param root   事件的来源聚合标识
         * @param parent 建立因果关系的前序事件
         */
        private TestDomainEvent(TestAggregateRootId root, TestDomainEvent parent) {
            super(new EntityIdPath(root), parent);
        }
    }

    /**
     * 测试用聚合标识。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestAggregateRootId implements AggregateRootId {
        /**
         * 组合类型化聚合标识所用的实体类型。
         */
        private static final EntityType TYPE = new StringEntityType("Order");
        /**
         * 用于标识往返转换的原始键值。
         */
        private final String value;

        /**
         * 保存可用于事件序列化的测试标识。
         *
         * @param value 测试聚合的标识值
         */
        private TestAggregateRootId(String value) {
            this.value = value;
        }

        /**
         * 读取标识所属的实体类型。
         *
         * @return 用于区分不同实体的类型
         */
        @Override
        public EntityType getType() {
            return TYPE;
        }

        /**
         * 读取不含类型前缀的实体键。
         *
         * @return 标识的业务值
         */
        @Override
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
            return TYPE.asString() + ":" + value;
        }
    }
}
