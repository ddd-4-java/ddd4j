package io.ddd4j.sample.order.app.integration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 端到端测试使用的订单读模型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Entity
@Table(name = "shop_reliable_order_projection")
public class ReliableOrderProjectionRow {

    /**
     * 关联业务订单与投影行的订单号。
     */
    @Id
    @Column(length = 64)
    private String orderNo;

    /**
     * 当前测试记录的租户标识。
     */
    @Column(nullable = false, length = 32)
    private String tenantId;

    /**
     * 由交易记录传递到投影的订单总额，单位为分。
     */
    @Column(nullable = false)
    private Long grossAmountCent;

    /**
     * 消费端用于识别来源事件的稳定标识。
     */
    @Column(nullable = false, unique = true, length = 128)
    private String eventId;

    /**
     * 为持久化框架加载已有记录提供无参构造入口。
     */
    public ReliableOrderProjectionRow() {
    }

    /**
     * 创建可用于消费幂等性断言的订单投影行。
     *
     * @param orderNo         用于关联交易和投影的订单号
     * @param tenantId        订单所属的租户
     * @param grossAmountCent 以分为单位的订单总额
     * @param eventId         触发本次投影写入的事件标识
     */
    public ReliableOrderProjectionRow(String orderNo, String tenantId, Long grossAmountCent, String eventId) {
        this.orderNo = orderNo;
        this.tenantId = tenantId;
        this.grossAmountCent = grossAmountCent;
        this.eventId = eventId;
    }

    /**
     * 读取订单业务编号。
     *
     * @return 订单号
     */
    public String getOrderNo() {
        return orderNo;
    }

    /**
     * 读取订单记录的租户归属。
     *
     * @return 租户标识
     */
    public String getTenantId() {
        return tenantId;
    }

    /**
     * 读取订单金额以核对投影结果。
     *
     * @return 以分为单位的订单总额
     */
    public Long getGrossAmountCent() {
        return grossAmountCent;
    }

    /**
     * 读取驱动该投影的事件标识。
     *
     * @return 来源事件标识
     */
    public String getEventId() {
        return eventId;
    }
}
