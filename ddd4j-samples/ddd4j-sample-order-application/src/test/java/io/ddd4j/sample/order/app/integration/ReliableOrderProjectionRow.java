package io.ddd4j.sample.order.app.integration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 端到端测试使用的订单读模型。
 */
@Entity
@Table(name = "shop_reliable_order_projection")
public class ReliableOrderProjectionRow {

    @Id
    @Column(length = 64)
    private String orderNo;

    @Column(nullable = false, length = 32)
    private String tenantId;

    @Column(nullable = false)
    private Long grossAmountCent;

    @Column(nullable = false, unique = true, length = 128)
    private String eventId;

    public ReliableOrderProjectionRow() {
    }

    public ReliableOrderProjectionRow(String orderNo, String tenantId, Long grossAmountCent, String eventId) {
        this.orderNo = orderNo;
        this.tenantId = tenantId;
        this.grossAmountCent = grossAmountCent;
        this.eventId = eventId;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public String getTenantId() {
        return tenantId;
    }

    public Long getGrossAmountCent() {
        return grossAmountCent;
    }

    public String getEventId() {
        return eventId;
    }
}
