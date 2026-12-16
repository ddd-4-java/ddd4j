package io.ddd4j.sample.domain.goods.query;

import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.cqrs.query.PropertyRef;
import io.ddd4j.core.cqrs.query.PropertySpace;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Set;

/**
 * 商品查询。交易目录用声明字段限定租户和商品编码，独立接口将筛选参数追加到同一条件列表。
 * 单规格价格条件直接引用 SKU，避免将它误当成 SPU 列。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class GoodsSpuQuery extends Query<GoodsSpu> {
    private static final Set<String> SORT_FIELDS = ImmutableSet.of("id", "createTime", "updateTime", "price");

    /**
     * 当前仓储限定的租户标识。
     */
    private String tenantId;
    /**
     * 租户内的商品编码，未指定时允许多条结果。
     */
    private String spuCode;

    /**
     * 绑定独立商品接口的编码参数。
     *
     * @param code 商品编码
     * @return 当前查询
     */
    public GoodsSpuQuery setSpuCode(String code) {
        this.spuCode = StrKit.isBlank(code) ? null : code;
        return this;
    }

    /**
     * 按商品名称片段查询。
     *
     * @param nameLike 名称片段
     * @return 当前查询
     */
    public GoodsSpuQuery setNameLike(String nameLike) {
        return like(StrKit.isNotBlank(nameLike), GoodsSpu::getSpuName, nameLike);
    }

    /**
     * 用审核、上架和删除字段表达独立商品状态。
     *
     * @param status 请求中的展示状态
     * @return 当前查询
     */
    public GoodsSpuQuery setStatus(GoodsStatus status) {
        if (Objects.nonNull(status)) {
            eq(GoodsSpu::getDeleted, status == GoodsStatus.DELETED ? 1 : 0);
            if (status != GoodsStatus.DELETED) {
                eq(GoodsSpu::getReviewState, status == GoodsStatus.DRAFT ? "DRAFT" : "APPROVED");
                eq(GoodsSpu::getIsOnSale, status == GoodsStatus.ON_SALE ? 1 : 0);
            }
        }
        return this;
    }

    /**
     * 限定单规格售价下界。
     *
     * @param priceMin 含边界的最低价，单位为元
     * @return 当前查询
     */
    public GoodsSpuQuery setPriceMin(BigDecimal priceMin) {
        return priceBound(">=", priceMin);
    }

    /**
     * 限定单规格售价上界。
     *
     * @param priceMax 含边界的最高价，单位为元
     * @return 当前查询
     */
    public GoodsSpuQuery setPriceMax(BigDecimal priceMax) {
        return priceBound("<=", priceMax);
    }

    private GoodsSpuQuery priceBound(String operator, BigDecimal amount) {
        if (Objects.nonNull(amount)) {
            addCondition(true, PropertyRef.domain(GoodsSku::getSalePriceCent), operator, amount.movePointRight(2));
        }
        return this;
    }

    /**
     * 仅接收独立商品 HTTP 接口的四种排序别名。
     *
     * @param orderBys 以逗号隔开的属性和排序方向
     * @return 当前查询
     */
    public GoodsSpuQuery setOrderBys(String orderBys) {
        if (StrKit.isNotBlank(orderBys)) {
            for (String clause : orderBys.split(",")) {
                String[] parts = StringUtils.strip(clause).split("_");
                if (parts.length == 2 && SORT_FIELDS.contains(parts[0])) {
                    addOrderBy(new PropertyRef(PropertySpace.DOMAIN, GoodsSpu.class, parts[0]),
                            "DESC".equalsIgnoreCase(parts[1]) ? "DESC" : "ASC");
                }
            }
        }
        return this;
    }
}
