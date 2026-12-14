package io.ddd4j.sample.order.app.integration;

import jakarta.persistence.*;

/**
 * 端到端测试使用的真实 MySQL 订单行。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Entity
@Table(name = "shop_reliable_order")
public class ReliableOrderRow {

    /**
     * 当前测试记录的标识。
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 当前测试记录的租户标识。
     */
    @Column(nullable = false, length = 32)
    private String tenantId;

    /**
     * 关联业务订单与投影行的订单号。
     */
    @Column(nullable = false, unique = true, length = 64)
    private String orderNo;

    /**
     * 由交易记录传递到投影的订单总额，单位为分。
     */
    @Column(nullable = false)
    private Long grossAmountCent;

    /**
     * 为持久化框架加载已有记录提供无参构造入口。
     */
    public ReliableOrderRow() {
    }

    /**
     * 创建用于核对交易和发件箱一致性的订单行。
     *
     * @param tenantId        订单所属的租户
     * @param orderNo         用于关联交易和投影的订单号
     * @param grossAmountCent 以分为单位的订单总额
     */
    public ReliableOrderRow(String tenantId, String orderNo, Long grossAmountCent) {
        this.tenantId = tenantId;
        this.orderNo = orderNo;
        this.grossAmountCent = grossAmountCent;
    }

    /**
     * 读取记录的主键。
     *
     * @return 当前记录标识
     */
    public Long getId() {
        return id;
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
     * 读取订单业务编号。
     *
     * @return 订单号
     */
    public String getOrderNo() {
        return orderNo;
    }

    /**
     * 读取订单金额以核对投影结果。
     *
     * @return 以分为单位的订单总额
     */
    public Long getGrossAmountCent() {
        return grossAmountCent;
    }
}
