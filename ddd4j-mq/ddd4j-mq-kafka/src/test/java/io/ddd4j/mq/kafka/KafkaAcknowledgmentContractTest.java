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
package io.ddd4j.mq.kafka;

import io.ddd4j.mq.message.MessageHeaders;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 通过 <code>mock()</code>、<code>org.mockito.Mockito.doThrow()</code>、<code>anyMap()</code> 验证 <code>KafkaAcknowledgmentContract</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class KafkaAcknowledgmentContractTest {

    /**
     * 验证被测调用 抛出 <code>IllegalStateException.class</code>，<code>acknowledgment.isAcknowledged()</code>为假，<code>acknowledgment.isAcknowledged()</code>为真。
     */
    @Test
    void failedCommitMustLeaveAcknowledgmentOpenForRetry() {
        Consumer<?, ?> consumer = mock(Consumer.class);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("orders", 1, 8L, "key", "body");
        KafkaMessageAcknowledgment acknowledgment = new KafkaMessageAcknowledgment(consumer, record);
        org.mockito.Mockito.doThrow(new IllegalStateException("commit unavailable"))
                .doNothing().when(consumer).commitSync(anyMap());

        assertThrows(IllegalStateException.class, acknowledgment::ack);
        assertFalse(acknowledgment.isAcknowledged(), "failed commit cannot confirm delivery");
        acknowledgment.ack();
        assertTrue(acknowledgment.isAcknowledged());
        org.mockito.Mockito.verify(consumer, org.mockito.Mockito.times(2)).commitSync(anyMap());
    }

    /**
     * 验证<code>acknowledgment.messageId()</code> 等于 <code>"stable-id"</code>，<code>acknowledgment.isAcknowledged()</code>为真。
     */
    @Test
    void shouldReadStableMessageIdAndCommitOffsetOnAck() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("orders", 1, 8L, "key", "body");
        record.headers().add(MessageHeaders.HEADER_MESSAGE_ID, "stable-id".getBytes(StandardCharsets.UTF_8));
        Consumer<?, ?> consumer = mock(Consumer.class);
        KafkaMessageAcknowledgment acknowledgment = new KafkaMessageAcknowledgment(consumer, record);

        assertEquals("stable-id", acknowledgment.messageId());
        acknowledgment.ack();

        TopicPartition partition = new TopicPartition("orders", 1);
        verify(consumer).commitSync(argThat((Map<TopicPartition, OffsetAndMetadata> offsets) -> offsets.size() == 1
                && offsets.containsKey(partition)
                && offsets.get(partition).offset() == 9L));
        assertTrue(acknowledgment.isAcknowledged());
    }
}
