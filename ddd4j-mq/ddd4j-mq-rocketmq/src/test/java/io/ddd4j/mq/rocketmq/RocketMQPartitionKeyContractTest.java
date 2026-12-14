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
package io.ddd4j.mq.rocketmq;

import io.ddd4j.mq.MQClient.PartitionKeyStrategy;
import io.ddd4j.mq.event.MQEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 验证三线 RocketMQ 分区键策略保持相同业务行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class RocketMQPartitionKeyContractTest {

    /**
     * 验证<code>client.partitionKey(event)</code>为空，<code>client.partitionKey(event)</code> 等于 <code>"created"</code>，<code>client.partitionKey(event)</code> 等于 <code>"created|tenant-a"</code>。
     */
    @Test
    void configuredStrategiesReturnTheSameKeys() {
        RocketMQProperties properties = new RocketMQProperties();
        RocketMQClient client = new RocketMQClient(properties);
        MQEvent event = new MQEvent();
        event.setTag("created");
        event.setTenantId("tenant-a");

        properties.setPartitionKeyStrategy(PartitionKeyStrategy.NONE);
        assertNull(client.partitionKey(event));
        properties.setPartitionKeyStrategy(PartitionKeyStrategy.TAG);
        assertEquals("created", client.partitionKey(event));
        properties.setPartitionKeyStrategy(PartitionKeyStrategy.TENANT);
        assertEquals("tenant-a", client.partitionKey(event));
        properties.setPartitionKeyStrategy(PartitionKeyStrategy.TAG_TENANT);
        assertEquals("created|tenant-a", client.partitionKey(event));
        properties.setPartitionKeyStrategy(PartitionKeyStrategy.CUSTOM);
        assertEquals("created|tenant-a", client.partitionKey(event));
    }

    /**
     * 验证<code>client.partitionKey(null)</code>为空。
     */
    @Test
    void nullEventFallsBackWithoutStartingBroker() {
        RocketMQClient client = new RocketMQClient(new RocketMQProperties());
        for (PartitionKeyStrategy strategy : PartitionKeyStrategy.values()) {
            RocketMQProperties properties = new RocketMQProperties();
            properties.setPartitionKeyStrategy(strategy);
            assertNull(new RocketMQClient(properties).partitionKey(null));
        }
        assertNull(client.partitionKey(null));
    }
}
