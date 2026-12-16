package io.ddd4j.sample.infrastructure.jpa.entity;

import io.ddd4j.data.jpa.entity.AuditEntityBase;
import io.ddd4j.sample.infrastructure.CatalogRows;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * JPA 映射 trade_order_item，沿用数据库生成的主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Entity
@Table(name = "trade_order_item")
@Getter
@Setter
public class TradeOrderItemEntity extends AuditEntityBase implements CatalogRows.TradeOrderItemRow {

    /**
     * 订单明细主键。
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /**
     * 租户标识。
     */
    @Column(name = "tenant_id", updatable = false)
    private String tenantId;

    /**
     * 所属本地交易订单主键。
     */
    @Column(name = "order_id")
    private Long orderId;

    /**
     * 订单内稳定行号，从1开始；重复同步复用原行号。
     */
    @Column(name = "line_no")
    private Integer lineNo;

    /**
     * 经确认的本地规格主键；目录未匹配时允许为空。
     */
    @Column(name = "sku_id")
    private Long skuId;

    /**
     * 购买时的商品名称，未知为空。
     */
    @Column(name = "product_name_snapshot")
    private String productNameSnapshot;

    /**
     * 购买时的规格名称，未知为空。
     */
    @Column(name = "sku_name_snapshot")
    private String skuNameSnapshot;

    /**
     * 该行购买数量，未知为空。
     */
    @Column(name = "quantity")
    private Long quantity;

    /**
     * 订单确认的商品单价，人民币分；未知为空。
     */
    @Column(name = "unit_price_cent")
    private Long unitPriceCent;

    /**
     * 当前应用身份只来自可信请求作用域，不接受请求体中的审计字段。
     */
    @PrePersist
    protected void assignCreator() {
        createdBy = CatalogRows.operatorId();
    }
}
