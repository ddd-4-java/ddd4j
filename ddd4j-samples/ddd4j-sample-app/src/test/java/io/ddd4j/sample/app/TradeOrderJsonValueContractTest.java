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
package io.ddd4j.sample.app;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.delivery.MQOutboxDispatchResult;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.sample.client.command.CreateGoodsSpuCmd;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.client.command.TradeOrderItemCmd;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 商品交易当前请求体及订单查询值契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class TradeOrderJsonValueContractTest {

    /**
     * 核对订单传输结构使用的 JSON 映射器。
     */
    private final JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();

    /**
     * 禁用自动属性发现以核对显式映射的读取器。
     */
    private final JsonMapper explicitReader = JsonMapper.builder()
            .addMixIn(MQOutboxDispatchResult.class, ExplicitProperties.class)
            .addMixIn(MQOutboxRecord.class, ExplicitProperties.class)
            .findAndAddModules().build();

    /**
     * 上架命令的五个公开属性能通过生产 mapper 读写。
     *
     * @throws Exception 业务消息的 JSON 序列化或反序列化失败时
     */
    @Test
    void goodsCommandRoundTripsPublicBodyProperties() throws Exception {
        String request = "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\","
                + "\"salePriceCent\":1250,\"shopId\":7}";
        CreateGoodsSpuCmd command = mapper.readValue(request, CreateGoodsSpuCmd.class);

        assertThat(command.getSpuName()).isEqualTo("Lunch");
        assertThat(command.getSkuCode()).isEqualTo("S1");
        assertThat(command.getSkuName()).isEqualTo("Weekday");
        assertThat(command.getSalePriceCent()).isEqualTo(1250L);
        assertThat(command.getShopId()).isEqualTo(7L);
        assertThat(mapper.readTree(mapper.writeValueAsString(command))).isEqualTo(mapper.readTree(request));
    }

    /**
     * 多规格请求不输出空的单规格占位字段，租户和商品编码由服务端绑定。
     *
     * @throws Exception 命令无法按输入结构往返时
     */
    @Test
    void multiSkuCommandKeepsOnlyListAndPublicFields() throws Exception {
        String request = """
                {"spuName":"Lunch","shopId":7,"skus":[
                  {"skuCode":"S1","skuName":"Weekday","salePriceCent":1250},
                  {"skuCode":"S2","skuName":"Weekend","salePriceCent":1600}]}
                """;
        CreateGoodsSpuCmd command = mapper.readValue(request, CreateGoodsSpuCmd.class);
        command.setTenantId("server");
        command.setSpuCode("LUNCH");
        assertThat(command.getSkus()).hasSize(2);
        assertThat(mapper.readTree(mapper.writeValueAsString(command))).isEqualTo(mapper.readTree(request));
    }

    /**
     * 订单项公开传输规格编号和数量，成交名称和单价由服务端查询。
     *
     * @throws Exception 业务消息的 JSON 序列化或反序列化失败时
     */
    @Test
    void orderItemRoundTripsSkuAndQuantity() throws Exception {
        String request = "{\"skuCode\":\"S1\",\"quantity\":2}";
        TradeOrderItemCmd item = mapper.readValue(request, TradeOrderItemCmd.class);

        assertThat(item.getSkuCode()).isEqualTo("S1");
        assertThat(item.getQuantity()).isEqualTo(2L);
        assertThat(mapper.readTree(mapper.writeValueAsString(item))).isEqualTo(mapper.readTree(request));
    }

    /**
     * 派发结果用显式构造器从全部五个字段恢复。
     *
     * @throws Exception 业务消息的 JSON 序列化或反序列化失败时
     */
    @Test
    void dispatchResultReadsExplicitPropertiesWithoutGetterDiscovery() throws Exception {
        String json = "{\"claimed\":5,\"published\":1,\"rescheduled\":2,\"dead\":1,\"confirmationLost\":1}";
        MQOutboxDispatchResult expected = new MQOutboxDispatchResult(5, 1, 2, 1, 1);

        assertThat(explicitReader.readValue(json, MQOutboxDispatchResult.class)).isEqualTo(expected);
        assertThat(mapper.readTree(mapper.writeValueAsString(expected))).isEqualTo(mapper.readTree(json));
    }

    /**
     * 以当前 Outbox 的显式字段恢复快照和 UTC 领取时刻。
     *
     * @throws Exception 业务消息的 JSON 序列化或反序列化失败时
     */
    @Test
    void outboxRecordReadsExplicitPropertiesWithoutGetterDiscovery() throws Exception {
        String json = "{\"messageId\":\"outbox-1\",\"destination\":\"trade-orders\",\"payload\":\"{}\","
                + "\"headers\":{\"X-Correlation-Id\":\"flow-1\"},\"status\":\"PENDING\","
                + "\"availableAt\":\"2026-12-11T10:25:00Z\",\"leaseOwner\":null,\"leaseUntil\":null,"
                + "\"attempts\":0,\"lastError\":null,\"publishedAt\":null}";
        MQOutboxRecord expected = MQOutboxRecord.pending("outbox-1", "trade-orders", "{}",
                Collections.singletonMap(MQDeliveryHeaders.CORRELATION_ID, "flow-1"),
                Instant.parse("2026-12-11T10:25:00Z"));

        assertThat(explicitReader.readValue(json, MQOutboxRecord.class)).isEqualTo(expected);
        assertThat(mapper.readValue(mapper.writeValueAsString(expected), MQOutboxRecord.class)).isEqualTo(expected);
    }

    /**
     * JSON 往返保留实际下单字段，租户和订单号始终由路由及请求上下文提供。
     *
     * @throws Exception 业务消息的 JSON 序列化或反序列化失败时
     */
    @Test
    void placementCommandRoundTripsBodyWithoutOverridingRequestKeys() throws Exception {
        String request = "{\"tenantId\":\"untrusted-tenant\",\"orderNo\":\"untrusted-order\","
                + "\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}";
        PlaceTradeOrderCmd command = mapper.readValue(request, PlaceTradeOrderCmd.class);
        assertThat(command.getTenantId()).isNull();
        assertThat(command.getOrderNo()).isNull();
        assertThat(command.getShopId()).isEqualTo(7L);
        assertThat(command.getItems()).singleElement().satisfies(item -> {
            assertThat(item.getSkuCode()).isEqualTo("S1");
            assertThat(item.getQuantity()).isEqualTo(2L);
        });

        String serialized = mapper.writeValueAsString(command);
        JsonNode body = mapper.readTree(serialized);
        assertThat(body.size()).isEqualTo(2);
        assertThat(body.has("tenantId")).isFalse();
        assertThat(body.has("orderNo")).isFalse();
        assertThat(mapper.readValue(serialized, PlaceTradeOrderCmd.class)).isEqualTo(command);
    }

    /**
     * 按路由生成的交易查询按租户和订单号比较，JSON 快照也无需订单状态输入。
     *
     * @throws Exception 业务消息的 JSON 序列化或反序列化失败时
     */
    @Test
    void tradeOrderQueryRetainsValueContractWithoutStatus() throws Exception {
        TradeOrderQuery query = new TradeOrderQuery("T1", "O1");

        assertThat(query).isEqualTo(new TradeOrderQuery("T1", "O1"))
                .isNotEqualTo(new TradeOrderQuery("T2", "O1"))
                .isNotEqualTo(new TradeOrderQuery("T1", "O2"));
        assertThat(query.hashCode()).isEqualTo(162506);
        assertThat(query.toString()).isEqualTo("TradeOrderQuery(tenantId=T1, orderNo=O1)");
        JsonNode json = mapper.readTree(mapper.writeValueAsString(query));
        assertThat(json.path("tenantId").asText()).isEqualTo("T1");
        assertThat(json.path("orderNo").asText()).isEqualTo("O1");
        assertThat(json.has("status")).isFalse();
        assertThat(json.has("orderState")).isFalse();
    }

    /**
     * 只为当前 Outbox 值关闭 Bean getter 的自动发现。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @JsonAutoDetect(getterVisibility = JsonAutoDetect.Visibility.NONE)
    private abstract static class ExplicitProperties {
    }
}
