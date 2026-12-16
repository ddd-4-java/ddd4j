package io.ddd4j.sample.infrastructure.mybatis.mapper;

import io.ddd4j.data.mybatis.repository.MybatisCrudMapper;
import io.ddd4j.sample.infrastructure.mybatis.entity.TradeOrderPO;
import org.apache.ibatis.annotations.*;

import java.io.Serializable;
import java.util.List;

import static io.ddd4j.sample.infrastructure.mybatis.MybatisTradeSession.TENANT;

/**
 * trade_order 的租户内读写。租户由当前事务绑定。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface TradeOrderMapper extends MybatisCrudMapper<TradeOrderPO> {
    /**
     * 写入本次交易的业务行，回填 MySQL 生成的主键。
     *
     * @param row 当前租户待写入的业务行
     * @return 插入行数
     */
    @Insert("INSERT INTO trade_order (tenant_id, order_no, order_kind, fulfillment_mode, shop_id, buyer_id, order_state,\n" +
                    "        fulfillment_state, refund_state, placed_time, paid_time, gross_amount_cent,\n" +
                    "        merchant_discount_cent, paid_amount_cent, created_time, created_by, updated_by)\n" +
                    "VALUES (#{tenantId}, #{orderNo}, #{orderKind}, #{fulfillmentMode}, #{shopId}, #{buyerId}, #{orderState},\n" +
                    "        #{fulfillmentState}, #{refundState}, #{placedTime}, #{paidTime}, #{grossAmountCent},\n" +
                    "        #{merchantDiscountCent}, #{paidAmountCent}, #{createdTime}, #{createdBy}, #{updatedBy})\n")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(TradeOrderPO row);

    @Override
    @Select("<script>" + TENANT + "SELECT * FROM trade_order WHERE tenant_id = #{scopeTenant} AND id = #{id} AND deleted = 0</script>")
    TradeOrderPO selectById(Serializable id);

    @Override
    @Select("<script>" + TENANT + "SELECT * FROM trade_order WHERE tenant_id = #{scopeTenant} AND deleted = 0</script>")
    List<TradeOrderPO> selectList();

    @Override
    @Update("<script>" + TENANT + "UPDATE trade_order SET order_state = #{orderState}, fulfillment_state = #{fulfillmentState},\n" +
                    "    refund_state = #{refundState}, paid_amount_cent = #{paidAmountCent}, paid_time = #{paidTime},\n" +
                    "    updated_time = #{updatedTime}, updated_by = #{updatedBy}\n" +
                    "WHERE tenant_id = #{scopeTenant} AND id = #{id} AND deleted = 0\n" + "</script>")
    int updateById(TradeOrderPO row);

    @Override
    @Update("<script>" + TENANT + "UPDATE trade_order SET deleted = 1, updated_time = CURRENT_TIMESTAMP(3) WHERE tenant_id = #{scopeTenant} AND id = #{id} AND deleted = 0</script>")
    int deleteById(Serializable id);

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
