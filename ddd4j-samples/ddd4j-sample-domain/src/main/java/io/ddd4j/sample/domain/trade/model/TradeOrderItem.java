package io.ddd4j.sample.domain.trade.model;

import io.ddd4j.core.ddd.model.Entity;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 包含商品、单价和数量的订单明细实体。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Value
@Builder
public class TradeOrderItem implements Entity<Long> {
    /**
     * 订单明细主键。
     */
    Long id;
    /**
     * 租户标识。
     */
    String tenantId;
    /**
     * 所属本地交易订单主键。
     */
    Long orderId;
    /**
     * 订单内稳定行号，从1开始；重复同步复用原行号。
     */
    Integer lineNo;
    /**
     * 经确认的本地规格主键；目录未匹配时允许为空。
     */
    Long skuId;
    /**
     * 购买时的商品名称，未知为空。
     */
    String productNameSnapshot;
    /**
     * 购买时的规格名称，未知为空。
     */
    String skuNameSnapshot;
    /**
     * 该行购买数量，未知为空。
     */
    Long quantity;
    /**
     * 订单确认的商品单价，人民币分；未知为空。
     */
    Long unitPriceCent;
    /**
     * 创建人ID，0表示系统。
     */
    Long createdBy;
    /**
     * 明细首次写入时间。
     */
    LocalDateTime createdTime;
    /**
     * 最近更新人ID，0表示系统。
     */
    Long updatedBy;
    /**
     * 最近更新时间。
     */
    LocalDateTime updatedTime;
    /**
     * 逻辑删除：0 正常，1 已删除。
     */
    Integer deleted;

    /**
     * 从目录报价构造独立的成交快照。
     *
     * @param tenant   租户编号
     * @param lineNo   订单内行号
     * @param offer    成交时的目录规格及价格
     * @param quantity 购买数量
     * @return 新的订单明细
     */
    public static TradeOrderItem fromOffer(String tenant, int lineNo, GoodsSkuOffer offer, Long quantity) {
        if (Objects.isNull(offer) || Objects.isNull(quantity) || quantity <= 0 || lineNo <= 0
                || Objects.isNull(offer.getSkuId()) || offer.getSkuId() <= 0
                || Objects.isNull(offer.getSalePriceCent()) || offer.getSalePriceCent() < 0) {
            throw new IllegalArgumentException("成交报价、行号或购买数量无效");
        }
        return builder().tenantId(tenant).lineNo(lineNo).skuId(offer.getSkuId())
                .productNameSnapshot(offer.getSpuName()).skuNameSnapshot(offer.getSkuName())
                .quantity(quantity).unitPriceCent(offer.getSalePriceCent()).build();
    }

    /**
     * 校验明细的订单归属、主键、行号和成交计价信息。
     *
     * @param parent 所属订单的主键，新建订单时为 {@code null}
     */
    void validateFor(Long parent) {
        boolean fresh = Objects.isNull(parent);
        if (!Objects.equals(parent, orderId) || Objects.isNull(lineNo) || lineNo <= 0
                || (fresh ? Objects.nonNull(id) : Objects.isNull(id) || id <= 0)) {
            throw new IllegalArgumentException("成交明细主键、行号或所属订单不一致");
        }
        if (fresh && (Objects.isNull(skuId) || Objects.isNull(quantity) || Objects.isNull(unitPriceCent))) {
            throw new IllegalArgumentException("新订单必须包含可计价的规格");
        }
        if ((Objects.nonNull(skuId) && skuId <= 0) || (Objects.nonNull(quantity) && quantity <= 0)
                || (Objects.nonNull(unitPriceCent) && unitPriceCent < 0)) {
            throw new IllegalArgumentException("成交明细中的规格、数量或单价无效");
        }
    }

    @Override
    public Long id() {
        return id;
    }

    /**
     * 使用成交单价乘以购买件数计算明细小计。
     *
     * @return 商品明细小计，单位为人民币分
     * @throws IllegalArgumentException 购买件数非正或单价缺失、为负
     * @throws ArithmeticException      乘积超出长整数范围
     */
    long subtotalCent() {
        if (Objects.isNull(quantity) || quantity <= 0 || Objects.isNull(unitPriceCent) || unitPriceCent < 0) {
            throw new IllegalArgumentException("成交明细须包含正数数量和非负单价");
        }
        return Math.multiplyExact(unitPriceCent, quantity);
    }
}
