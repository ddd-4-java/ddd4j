package io.ddd4j.sample.infrastructure.mybatisplus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import io.ddd4j.sample.infrastructure.mybatisplus.entity.TradeOrderPO;

import org.apache.ibatis.annotations.Param;

/**
 * trade_order 的租户内读写。租户条件由当前会话的拦截器补齐。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface TradeOrderMapper extends BaseMapper<TradeOrderPO> {

    /**
     * 锁定当前租户的订单头。
     *
     * @param tenant  当前交易的租户编号
     * @param orderNo 租户内的订单编号
     * @return 当前可见且已锁定的订单头
     */
    TradeOrderPO lockByOrderNo(@Param("tenant") String tenant, @Param("orderNo") String orderNo);

    /**
     * 只允许改变支付、退款和履约状态。
     *
     * @param row          当前租户待写入的业务行
     * @param firstPayment 首次确认时同时保留本次支付的请求摘要和审计字段
     * @return 状态更新影响的行数
     */
    int updateTradeState(@Param("row") TradeOrderPO row, @Param("firstPayment") boolean firstPayment);
}
