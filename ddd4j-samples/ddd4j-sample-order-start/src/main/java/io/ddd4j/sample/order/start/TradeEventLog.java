package io.ddd4j.sample.order.start;

import io.ddd4j.core.ddd.event.DomainEvent;
import lombok.extern.slf4j.Slf4j;

/**
 * 控制台观察器，用于展示本地交易事件的订阅。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public final class TradeEventLog {
    /**
     * 限制工具类实例化。
     */
    private TradeEventLog() {
    }

    /**
     * 记录接收到的领域事件类型。
     *
     * @param event 框架发出的事件
     */
    public static void accept(Object event) {
        if (event instanceof DomainEvent<?>) {
            DomainEvent<?> domainEvent = (DomainEvent<?>) event;
            log.debug("Catalog event {}", domainEvent.getClass().getSimpleName());
        }
    }
}
