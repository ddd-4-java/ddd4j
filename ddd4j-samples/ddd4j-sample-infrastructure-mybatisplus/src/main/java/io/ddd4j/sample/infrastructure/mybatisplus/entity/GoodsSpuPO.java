package io.ddd4j.sample.infrastructure.mybatisplus.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.ddd4j.data.mybatisplus.entity.TenantAwareEntity;
import io.ddd4j.sample.infrastructure.CatalogRows;
import lombok.Getter;
import lombok.Setter;

/**
 * MyBatis-Plus 映射 goods_spu，沿用数据库生成的主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@TableName("goods_spu")
@Getter
@Setter
public class GoodsSpuPO extends TenantAwareEntity implements CatalogRows.GoodsSpuRow {

    /**
     * 商品主键。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 租户内稳定商品编码，创建后不可变。
     */
    private String spuCode;

    /**
     * 对客商品名称。
     */
    private String spuName;

    /**
     * 商品形态：PACKAGE 套餐，VOUCHER 代金券，OTHER 其他已识别形态。
     */
    private String productKind;

    /**
     * 业务商品分类主键，未归类时为空。
     */
    private Long categoryId;

    /**
     * 有序商品图片地址数组，首项为主图。
     */
    private String imageUrls;

    /**
     * 适用的本地门店ID字符串数组；空数组表示无适用门店，NULL表示范围待确认，不表示全部门店。
     */
    private String applicableShopIds;

    /**
     * 本次商品资料审核进度：DRAFT 草稿，PENDING 待审，APPROVED 通过，REJECTED 驳回。
     */
    private String reviewState;

    /**
     * 最近一次业务审核意见。
     */
    private String reviewNote;

    /**
     * 是否展示给顾客：0 隐藏，1 展示；独立于可售状态。
     */
    private Integer isVisible;

    /**
     * 业务是否开放购买：0 停售，1 可售；仍需校验门店、规格及库存规则。
     */
    private Integer isOnSale;
}
