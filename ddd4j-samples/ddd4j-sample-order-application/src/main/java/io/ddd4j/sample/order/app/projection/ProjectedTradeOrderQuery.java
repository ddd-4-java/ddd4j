package io.ddd4j.sample.order.app.projection;

import lombok.Value;

/**
 * 查询已经构建的交易视图。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Value
public class ProjectedTradeOrderQuery {
    /**
     * 业务所属租户标识。
     */
    String tenantId;
    /**
     * 租户内唯一的业务订单号。
     */
    String orderNo;
}
