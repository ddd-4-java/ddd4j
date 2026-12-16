package io.ddd4j.sample.domain.trade.repository;

import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.sample.domain.trade.model.TradeOrder;

import reactor.core.publisher.Mono;

/**
 * 当前租户的响应式订单仓储，调用方不持有数据库连接或持久化对象。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface ReactiveTradeOrderRepository {
    /**
     * 同一事务内新增订单及其明细。
     *
     * @param model 待保存的聚合
     * @return 包含数据库主键的完整聚合
     */
    Mono<TradeOrder> save(TradeOrder model);

    /**
     * 按主键更新已锁定的订单，保持原成交明细。
     *
     * @param order 完成状态转换的订单
     * @return 更新后的订单，租户不符或未命中时发出状态冲突错误
     */
    Mono<TradeOrder> updateById(TradeOrder order);

    /**
     * 读取订单和成交明细。
     *
     * @param orderNo 租户内的订单编号
     * @return 当前租户的订单及明细
     */
    Mono<TradeOrder> findByOrderNo(String orderNo);

    /**
     * 在同一连接上锁定当前租户可见的订单。
     *
     * @param orderNo 租户内的订单编号
     * @return 已持有排他锁的订单及明细
     */
    Mono<TradeOrder> lockByOrderNo(String orderNo);

    /**
     * 在当前事务内分页读取聚合，按本页主键批量恢复必需明细。
     *
     * @param query 租户、筛选、排序及分页条件
     * @return 包含本页明细和总数的分页结果
     */
    Mono<Page<TradeOrder>> page(Query<TradeOrder> query);
}
