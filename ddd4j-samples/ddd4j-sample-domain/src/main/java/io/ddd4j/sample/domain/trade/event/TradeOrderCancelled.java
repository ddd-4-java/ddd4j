package io.ddd4j.sample.domain.trade.event;

import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.StringEntityId;
import lombok.Getter;

/**
 * 订单已取消。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
public final class TradeOrderCancelled extends DomainEvent<StringEntityId> {
    /**
     * 租户编号。
     */
    private final String tenantId;
    /**
     * 租户内订单编号。
     */
    private final String orderNo;

    /**
     * 记录订单取消后的事件。
     *
     * @param tenantId 租户编号
     * @param orderId  订单主键
     * @param orderNo  租户内订单编号
     */
    public TradeOrderCancelled(String tenantId, Long orderId, String orderNo) {
        super(String.valueOf(orderId));
        this.tenantId = tenantId;
        this.orderNo = orderNo;
    }
}
