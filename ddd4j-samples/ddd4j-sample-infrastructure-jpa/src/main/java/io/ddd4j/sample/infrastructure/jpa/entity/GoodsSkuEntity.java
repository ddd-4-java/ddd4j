package io.ddd4j.sample.infrastructure.jpa.entity;

import io.ddd4j.data.jpa.entity.AuditEntityBase;
import io.ddd4j.sample.infrastructure.CatalogRows;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * JPA 映射 goods_sku，沿用数据库生成的主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Entity
@Table(name = "goods_sku")
@Getter
@Setter
public class GoodsSkuEntity extends AuditEntityBase implements CatalogRows.GoodsSkuRow {

    /**
     * 销售规格主键。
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
     * 所属本地商品主键。
     */
    @Column(name = "spu_id")
    private Long spuId;

    /**
     * 租户内稳定规格编码，创建后不可变。
     */
    @Column(name = "sku_code")
    private String skuCode;

    /**
     * 可购买的规格名称。
     */
    @Column(name = "sku_name")
    private String skuName;

    /**
     * 当前销售单价，人民币分；NULL表示尚未定价，0表示免费。
     */
    @Column(name = "sale_price_cent")
    private Long salePriceCent;

    /**
     * 展示参考价，人民币分；未设置时为空。
     */
    @Column(name = "list_price_cent")
    private Long listPriceCent;

    /**
     * 库存规则：UNSET 待配置，UNLIMITED 不限量，LIMITED 限量。
     */
    @Column(name = "stock_mode")
    private String stockMode;

    /**
     * 该规格配置的销售总量上限；仅限量时有值，不表示实时可用库存。
     */
    @Column(name = "stock_limit")
    private Long stockLimit;

    /**
     * 当前应用身份只来自可信请求作用域，不接受请求体中的审计字段。
     */
    @PrePersist
    protected void assignCreator() {
        createdBy = CatalogRows.operatorId();
    }

    /**
     * 在已有的更新时间回调之外记录操作人。
     */
    @PreUpdate
    protected void assignEditor() {
        updatedBy = CatalogRows.operatorId();
    }

    /**
     * 交易明细继续引用原主键，商品维护只标记逻辑删除。
     */
    public void markDeleted() {
        deleted = 1;
    }
}
