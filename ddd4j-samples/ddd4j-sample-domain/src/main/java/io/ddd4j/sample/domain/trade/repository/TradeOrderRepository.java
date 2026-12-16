package io.ddd4j.sample.domain.trade.repository;

import java.util.NoSuchElementException;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.sample.domain.trade.model.TradeOrder;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 交易订单聚合的租户内持久化端口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface TradeOrderRepository extends Repository<TradeOrder, Long> {

    /**
     * 读取当前租户内匹配编号和条件的聚合，并按查询指定的顺序返回。
     *
     * @param code  可选业务编号
     * @param query 聚合筛选和排序条件
     * @return 包含子项的有序聚合列表
     */
    default List<TradeOrder> findMatching(String code, Query<TradeOrder> query) {
        List<TradeOrder> matches = findList(query);
        if (Objects.isNull(code)) {
            return matches;
        }
        return matches.stream().filter(row -> code.equals(row.getOrderNo())).collect(Collectors.toList());
    }

    /**
     * 在当前租户查询指定订单。
     *
     * @param orderNo 租户内订单编号
     * @return 订单聚合，不存在时抛出 {@link java.util.NoSuchElementException}
     */
    TradeOrder findByOrderNo(String orderNo);

    /**
     * 在事务中锁定指定订单以串行化状态修改。
     *
     * @param orderNo 租户内订单编号
     * @return 已锁定的订单，不存在时抛出 {@link java.util.NoSuchElementException}
     */
    TradeOrder lockByOrderNo(String orderNo);
}
