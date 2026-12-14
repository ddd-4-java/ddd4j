package io.ddd4j.ddd.clean.fixture.domain;

import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.PublishResult;
import io.ddd4j.mq.integration.ReliableEventWriter;

import java.time.Instant;

/**
 * 测试用反例：领域对象直接发布集成事件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class IntegrationEventDomain {
    /**
     * 构造领域对象直接发布集成事件的违规依赖。
     *
     * @param writer 测试领域对象直接引用的集成事件写入器
     * @param event  当前用例交给处理器的事件
     * @return 供架构规则识别的发布调用结果
     */
    public PublishResult publish(ReliableEventWriter writer, IntegrationEventEnvelope event) {
        return writer.append(event, "orders", Instant.EPOCH);
    }
}
