package io.ddd4j.sample.order.infrastructure.persistence;

import io.ddd4j.core.cqrs.query.PropertyRef;
import io.ddd4j.sample.order.domain.model.GoodsSpu;
import io.ddd4j.sample.order.domain.model.TradeOrder;
import io.ddd4j.sample.order.infrastructure.persistence.po.GoodsSpuPO;
import io.ddd4j.sample.order.infrastructure.persistence.po.TradeOrderPO;

/**
 * MyBatis XML 的主表字段和 SQL 运算符白名单。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogQueryColumns {
    /**
     * XML 通过静态方法验证查询标识符。
     */
    private CatalogQueryColumns() {
    }

    /**
     * 校验属性归属并返回当前主表的列名。
     *
     * @param aggregate 映射语句固定的聚合类型
     * @param property  框架查询解析的属性引用
     * @return 业务主表中的列名
     */
    public static String column(String aggregate, PropertyRef property) {
        if ("GoodsSpu".equals(aggregate)) {
            property.requireCompatible(GoodsSpu.class, GoodsSpuPO.class);
            switch (property.getProperty()) {
                case "applicableShopIds":
                    return "applicable_shop_ids";
                case "categoryId":
                    return "category_id";
                case "imageUrls":
                    return "image_urls";
                case "isOnSale":
                    return "is_on_sale";
                case "isVisible":
                    return "is_visible";
                case "productKind":
                    return "product_kind";
                case "reviewNote":
                    return "review_note";
                case "reviewState":
                    return "review_state";
                case "spuCode":
                    return "spu_code";
                case "spuName":
                    return "spu_name";
                default:
                    break;
            }
        } else if ("TradeOrder".equals(aggregate)) {
            property.requireCompatible(TradeOrder.class, TradeOrderPO.class);
            switch (property.getProperty()) {
                case "buyerId":
                    return "buyer_id";
                case "fulfillmentMode":
                    return "fulfillment_mode";
                case "fulfillmentState":
                    return "fulfillment_state";
                case "grossAmountCent":
                    return "gross_amount_cent";
                case "merchantDiscountCent":
                    return "merchant_discount_cent";
                case "orderKind":
                    return "order_kind";
                case "orderNo":
                    return "order_no";
                case "orderState":
                    return "order_state";
                case "paidAmountCent":
                    return "paid_amount_cent";
                case "paidTime":
                    return "paid_time";
                case "placedTime":
                    return "placed_time";
                case "refundState":
                    return "refund_state";
                case "shopId":
                    return "shop_id";
                default:
                    break;
            }
        } else {
            throw new IllegalArgumentException("未知聚合 " + aggregate);
        }
        switch (property.getProperty()) {
            case "createdBy":
                return "created_by";
            case "createdTime":
                return "created_time";
            case "deleted":
                return "deleted";
            case "id":
                return "id";
            case "tenantId":
                return "tenant_id";
            case "updatedBy":
                return "updated_by";
            case "updatedTime":
                return "updated_time";
            default:
                throw new IllegalArgumentException("无法查询主表属性 " + property.getProperty());
        }
    }

    /**
     * 校验标量比较运算符。
     *
     * @param operator 框架条件运算符
     * @return SQL 比较符
     */
    public static String comparison(String operator) {
        switch (operator) {
            case "=":
            case "<>":
            case ">":
            case ">=":
            case "<":
            case "<=":
                return operator;
            default:
                throw new IllegalArgumentException("不支持的比较运算符 " + operator);
        }
    }

    /**
     * 校验排序方向。
     *
     * @param operator 框架排序方向
     * @return SQL 排序方向
     */
    public static String direction(String operator) {
        if ("ASC".equals(operator) || "DESC".equals(operator)) {
            return operator;
        }
        throw new IllegalArgumentException("无效排序方向 " + operator);
    }
}
