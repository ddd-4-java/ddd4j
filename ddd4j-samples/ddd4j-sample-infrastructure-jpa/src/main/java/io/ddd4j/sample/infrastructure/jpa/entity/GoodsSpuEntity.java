package io.ddd4j.sample.infrastructure.jpa.entity;

import io.ddd4j.data.jpa.entity.AuditEntityBase;
import io.ddd4j.sample.infrastructure.CatalogRows;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.hibernate.annotations.SQLRestriction;

import java.util.List;

/**
 * JPA 映射 goods_spu，沿用数据库生成的主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Entity
@Table(name = "goods_spu")
@Getter
@Setter
public class GoodsSpuEntity extends AuditEntityBase implements CatalogRows.GoodsSpuRow {

    /**
     * 商品主键。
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
     * 租户内稳定商品编码，创建后不可变。
     */
    @Column(name = "spu_code")
    private String spuCode;

    /**
     * 对客商品名称。
     */
    @Column(name = "spu_name")
    private String spuName;

    /**
     * 商品形态：PACKAGE 套餐，VOUCHER 代金券，OTHER 其他已识别形态。
     */
    @Column(name = "product_kind")
    private String productKind;

    /**
     * 业务商品分类主键，未归类时为空。
     */
    @Column(name = "category_id")
    private Long categoryId;

    /**
     * 有序商品图片地址数组，首项为主图。
     */
    @Column(name = "image_urls")
    private String imageUrls;

    /**
     * 适用的本地门店ID字符串数组；空数组表示无适用门店，NULL表示范围待确认，不表示全部门店。
     */
    @Column(name = "applicable_shop_ids")
    private String applicableShopIds;

    /**
     * 本次商品资料审核进度：DRAFT 草稿，PENDING 待审，APPROVED 通过，REJECTED 驳回。
     */
    @Column(name = "review_state")
    private String reviewState;

    /**
     * 最近一次业务审核意见。
     */
    @Column(name = "review_note")
    private String reviewNote;

    /**
     * 是否展示给顾客：0 隐藏，1 展示；独立于可售状态。
     */
    @Column(name = "is_visible")
    private Integer isVisible;

    /**
     * 业务是否开放购买：0 停售，1 可售；仍需校验门店、规格及库存规则。
     */
    @Column(name = "is_on_sale")
    private Integer isOnSale;

    /**
     * 数据库复合外键保证父子同租户。分页后按父查询一次装入活动子项。
     */
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "spu_id", insertable = false, updatable = false)
    @Fetch(FetchMode.SUBSELECT)
    @SQLRestriction("deleted = 0")
    @OrderBy("id ASC")
    private List<GoodsSkuEntity> skus;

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

    /**
     * 仅修改子规格时父行也要反映本次商品维护。
     */
    public void markEdited() {
        updatedBy = CatalogRows.operatorId();
        updatedTime = auditTime();
    }
}
