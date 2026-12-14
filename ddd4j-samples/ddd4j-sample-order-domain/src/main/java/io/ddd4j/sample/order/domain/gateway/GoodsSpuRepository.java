package io.ddd4j.sample.order.domain.gateway;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.sample.order.domain.model.GoodsSkuOffer;
import io.ddd4j.sample.order.domain.model.GoodsSpu;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 商品聚合和门店规格报价的持久化端口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface GoodsSpuRepository extends Repository<GoodsSpu, Long> {
    /**
     * 读取当前租户内匹配编号和条件的聚合，并按查询指定的顺序返回。
     *
     * @param code  可选业务编号
     * @param query 聚合筛选和排序条件
     * @return 包含子项的有序聚合列表
     */
    default List<GoodsSpu> findMatching(String code, Query<GoodsSpu> query) {
        List<GoodsSpu> matches = findList(query);
        if (Objects.isNull(code)) {
            return matches;
        }
        return matches.stream().filter(row -> code.equals(row.getSpuCode())).collect(Collectors.toList());
    }


    /**
     * 在当前租户查询指定商品。
     *
     * @param code 业务编号
     * @return 商品聚合；不存在时返回 {@code null}
     */
    GoodsSpu findByCode(String code);

    /**
     * 按门店和规格编号查询可用的成交数据。
     *
     * @param shopId  门店主键
     * @param skuCode 租户内 SKU 编号
     * @return 可成交的规格报价；不存在时返回 {@code null}
     */
    GoodsSkuOffer findOffer(long shopId, String skuCode);
}
