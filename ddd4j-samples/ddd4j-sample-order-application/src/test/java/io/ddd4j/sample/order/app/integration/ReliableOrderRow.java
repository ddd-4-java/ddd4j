package io.ddd4j.sample.order.app.integration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 端到端测试使用的真实 MySQL 订单行。
 */
@Entity
@Table(name = "shop_reliable_order")
public class ReliableOrderRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String tenantId;

    @Column(nullable = false, unique = true, length = 64)
    private String orderNo;

    @Column(nullable = false)
    private Long grossAmountCent;

    public ReliableOrderRow() {
    }

    public ReliableOrderRow(String tenantId, String orderNo, Long grossAmountCent) {
        this.tenantId = tenantId;
        this.orderNo = orderNo;
        this.grossAmountCent = grossAmountCent;
    }

    public Long getId() {
        return id;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public Long getGrossAmountCent() {
        return grossAmountCent;
    }
}
