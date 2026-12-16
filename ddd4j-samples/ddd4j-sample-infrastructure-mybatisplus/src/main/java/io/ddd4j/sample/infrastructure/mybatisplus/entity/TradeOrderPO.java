package io.ddd4j.sample.infrastructure.mybatisplus.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.ddd4j.data.mybatisplus.entity.TenantAwareEntity;
import io.ddd4j.sample.infrastructure.CatalogRows;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * MyBatis-Plus 映射 trade_order，沿用数据库生成的主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@TableName("trade_order")
@Getter
@Setter
public class TradeOrderPO extends TenantAwareEntity implements CatalogRows.TradeOrderRow {

    /**
     * 交易订单主键。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 租户内稳定业务订单号，推送及补查共用。
     */
    private String orderNo;

    /**
     * 业务交易形态，如团购 GROUP_BUY 或预付 PREPAY；未确认时为空。
     */
    private String orderKind;

    /**
     * 约定履约方式，如凭券使用 VOUCHER、到店自提 PICKUP 或预约 RESERVATION；未确认时为空。
     */
    private String fulfillmentMode;

    /**
     * 已确认的本地下单门店ID。
     */
    private Long shopId;

    /**
     * 已确认的本地买家ID。
     */
    private Long buyerId;

    /**
     * 交易生命周期：CREATED 已创建，AWAITING_PAYMENT 待支付，CONFIRMED 已成立，CANCELLED 已取消，CLOSED 已关闭；未知为空。
     */
    private String orderState;

    /**
     * 履约结果：PENDING 待履约，PARTIAL 部分完成，FULFILLED 全部完成，EXPIRED 已过期；未知为空。
     */
    private String fulfillmentState;

    /**
     * 最近已确认的退款处理状态：NONE 无退款，PROCESSING 处理中，SUCCEEDED 成功，FAILED 失败；未知为空。
     */
    private String refundState;

    /**
     * 业务下单时间，UTC；未知为空。
     */
    private LocalDateTime placedTime;

    /**
     * 支付成功时间，UTC；未知为空。
     */
    private LocalDateTime paidTime;

    /**
     * 整单优惠前金额，人民币分；未知为空。
     */
    private Long grossAmountCent;

    /**
     * 商家承担的优惠金额，人民币分；未知为空。
     */
    private Long merchantDiscountCent;

    /**
     * 买家实际支付金额，人民币分；未知为空，不扣减后续退款。
     */
    private Long paidAmountCent;

    /**
     * 首次确认请求的 SHA-256 摘要。
     */
    private String paymentKeyHash;

    /**
     * 首次确认操作人。
     */
    private Long paymentConfirmedBy;

    /**
     * 首次确认时的更新审计时间。
     */
    private LocalDateTime paymentConfirmedTime;
}
