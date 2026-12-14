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
package io.ddd4j.sample.order.app.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import io.ddd4j.sample.order.domain.event.TradeOrderPlaced;

import java.util.Objects;

/**
 * 将订单领域事实映射为稳定的 catalog 集成事件，不暴露 Java 类型作为公开协议。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class TradeOrderIntegrationEventMapper implements IntegrationEventMapper<TradeOrderPlaced> {

    /**
     * 处理事件或消息头 JSON 的映射器。
     */
    private final ObjectMapper objectMapper;

    /**
     * 使用默认 Java Time 模块发现配置创建映射器。
     */
    public TradeOrderIntegrationEventMapper() {
        this(JsonMapper.builder().findAndAddModules().build());
    }

    /**
     * 使用指定公开协议序列化器创建映射器。
     *
     * @param objectMapper JSON 序列化器
     */
    public TradeOrderIntegrationEventMapper(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * 从已提交订单事件生成 catalog.trade-order-placed 的版本一协议。
     *
     * @param event 订单下单领域事件
     * @return 独立集成事件信封
     */
    @Override
    public IntegrationEventEnvelope map(TradeOrderPlaced event) {
        TradeOrderPlaced actual = Objects.requireNonNull(event, "event must not be null");
        ObjectNode payload = objectMapper.createObjectNode()
                .put("tenantId", actual.getTenantId())
                .put("orderNo", actual.getOrderNo())
                .put("grossAmountCent", actual.getGrossAmountCent())
                .put("itemCount", actual.getItemCount());
        return IntegrationEventEnvelope.builder()
                .fromDomainEvent(actual)
                .aggregateType("TradeOrder")
                .aggregateId(actual.getOrderNo())
                .eventType("catalog.trade-order-placed")
                .schemaVersion(1)
                .tenantId(actual.getTenantId())
                .payload(payload)
                .build();
    }
}
