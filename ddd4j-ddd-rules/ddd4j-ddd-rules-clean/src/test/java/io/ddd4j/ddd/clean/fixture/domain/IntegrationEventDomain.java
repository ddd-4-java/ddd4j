package io.ddd4j.ddd.clean.fixture.domain;

import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.PublishResult;
import io.ddd4j.mq.integration.ReliableEventWriter;

import java.time.Instant;

/**
 * 测试用反例：领域对象直接发布集成事件。
 */
public final class IntegrationEventDomain {
    public PublishResult publish(ReliableEventWriter writer, IntegrationEventEnvelope event) {
        return writer.append(event, "orders", Instant.EPOCH);
    }
}
