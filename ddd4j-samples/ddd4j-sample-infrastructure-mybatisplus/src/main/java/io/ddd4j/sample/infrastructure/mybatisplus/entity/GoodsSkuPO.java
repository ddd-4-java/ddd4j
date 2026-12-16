package io.ddd4j.sample.infrastructure.mybatisplus.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.ddd4j.data.mybatisplus.entity.TenantAwareEntity;
import io.ddd4j.sample.infrastructure.CatalogRows;
import lombok.Getter;
import lombok.Setter;

/**
 * MyBatis-Plus 映射 goods_sku，沿用数据库生成的主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@TableName("goods_sku")
@Getter
@Setter
public class GoodsSkuPO extends TenantAwareEntity implements CatalogRows.GoodsSkuRow {

    /**
     * 销售规格主键。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 所属本地商品主键。
     */
    private Long spuId;

    /**
     * 租户内稳定规格编码，创建后不可变。
     */
    private String skuCode;

    /**
     * 可购买的规格名称。
     */
    private String skuName;

    /**
     * 当前销售单价，人民币分；NULL表示尚未定价，0表示免费。
     */
    private Long salePriceCent;

    /**
     * 展示参考价，人民币分；未设置时为空。
     */
    private Long listPriceCent;

    /**
     * 库存规则：UNSET 待配置，UNLIMITED 不限量，LIMITED 限量。
     */
    private String stockMode;

    /**
     * 该规格配置的销售总量上限；仅限量时有值，不表示实时可用库存。
     */
    private Long stockLimit;
}
