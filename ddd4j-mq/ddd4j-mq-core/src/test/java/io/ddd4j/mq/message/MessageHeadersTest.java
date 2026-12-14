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
package io.ddd4j.mq.message;

import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 验证 <code>MessageHeaders</code> 在<code>messageIdHeader</code>等操作中的行为契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class MessageHeadersTest {

    /**
     * 验证<code>MessageHeaders.HEADER_MESSAGE_ID</code> 等于 <code>MQDeliveryHeaders.MESSAGE_ID</code>，<code>MessageHeaders.HEADER_MESSAGE_ID</code> 不等于 <code>MessageHeaders.LEGACY_HEADER_MESSAGE_ID</code>。
     */
    @Test
    void messageIdHeader_shouldUseTheStableDeliveryContract() {
        assertEquals(MQDeliveryHeaders.MESSAGE_ID, MessageHeaders.HEADER_MESSAGE_ID);
        assertNotEquals(MessageHeaders.LEGACY_HEADER_MESSAGE_ID, MessageHeaders.HEADER_MESSAGE_ID);
    }
}
