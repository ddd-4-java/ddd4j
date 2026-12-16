package io.ddd4j.sample.app.rbac;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 商品与交易用例的稳定权限码，原生认证后端共用。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@RequiredArgsConstructor
public enum TradeAction {
    /**
     * 读取商品详情、分页及批量结果。
     */
    GOODS_QUERY("goods:spu:query"),
    /**
     * 创建商品和首个规格。
     */
    GOODS_CREATE("goods:spu:create"),
    /**
     * 维护商品名称和规格。
     */
    GOODS_UPDATE("goods:spu:update"),
    /**
     * 逻辑删除商品。
     */
    GOODS_DELETE("goods:spu:delete"),
    /**
     * 变更上下架状态。
     */
    GOODS_SALE("goods:spu:sale"),
    /**
     * 批量调整规格售价。
     */
    SKU_PRICE("goods:sku:price"),
    /**
     * 查询订单及成交快照。
     */
    ORDER_QUERY("trade:order:query"),
    /**
     * 按当前商品价格提交订单。
     */
    ORDER_CREATE("trade:order:create"),
    /**
     * 确认订单支付。
     */
    ORDER_PAY("trade:order:pay"),
    /**
     * 取消待支付订单。
     */
    ORDER_CANCEL("trade:order:cancel"),
    /**
     * 确认已支付订单履约。
     */
    ORDER_FULFILL("trade:order:fulfill");

    /**
     * 交给宿主授权后端匹配的权限码。
     */
    private final String code;
}
