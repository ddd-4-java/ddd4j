package io.ddd4j.sample.infrastructure.mybatisplus.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.ddd4j.data.mybatisplus.entity.TenantAwareEntity;
import io.ddd4j.sample.infrastructure.CatalogRows;
import lombok.Getter;
import lombok.Setter;

/**
 * MyBatis-Plus 映射 trade_order_item，沿用数据库生成的主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@TableName("trade_order_item")
@Getter
@Setter
public class TradeOrderItemPO extends TenantAwareEntity implements CatalogRows.TradeOrderItemRow {

    /**
     * 订单明细主键。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 所属本地交易订单主键。
     */
    private Long orderId;

    /**
     * 订单内稳定行号，从1开始；重复同步复用原行号。
     */
    private Integer lineNo;

    /**
     * 经确认的本地规格主键；目录未匹配时允许为空。
     */
    private Long skuId;

    /**
     * 购买时的商品名称，未知为空。
     */
    private String productNameSnapshot;

    /**
     * 购买时的规格名称，未知为空。
     */
    private String skuNameSnapshot;

    /**
     * 该行购买数量，未知为空。
     */
    private Long quantity;

    /**
     * 订单确认的商品单价，人民币分；未知为空。
     */
    private Long unitPriceCent;
}
