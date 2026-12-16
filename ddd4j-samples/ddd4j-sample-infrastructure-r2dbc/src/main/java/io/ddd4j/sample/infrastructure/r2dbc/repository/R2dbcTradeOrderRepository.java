package io.ddd4j.sample.infrastructure.r2dbc.repository;

import io.ddd4j.data.r2dbc.repository.R2dbcAggregateRepository;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.domain.trade.repository.ReactiveTradeOrderRepository;
import io.ddd4j.sample.infrastructure.r2dbc.entity.TradeOrderPO;

/**
 * R2DBC 的订单快照与状态变更仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface R2dbcTradeOrderRepository extends ReactiveTradeOrderRepository,
        R2dbcAggregateRepository<TradeOrder, TradeOrderPO, TradeOrderQuery, Long> {
}
