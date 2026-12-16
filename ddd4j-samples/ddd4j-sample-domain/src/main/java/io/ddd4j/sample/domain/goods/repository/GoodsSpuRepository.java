package io.ddd4j.sample.domain.goods.repository;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;

import java.util.List;
import java.util.NoSuchElementException;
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
     * @return 商品聚合，不存在时抛出 {@link java.util.NoSuchElementException}
     */
    GoodsSpu findByCode(String code);

    /**
     * 按门店和规格编号查询可用的成交数据。
     *
     * @param shopId  门店主键
     * @param skuCode 租户内 SKU 编号
     * @return 可成交的规格报价，不存在时抛出 {@link java.util.NoSuchElementException}
     */
    GoodsSkuOffer findOffer(long shopId, String skuCode);

    /**
     * 锁定租户内商品并读取完整规格，锁在当前业务事务结束时释放。
     *
     * @param spuCode 商品编码
     * @return 待维护的商品聚合
     */
    GoodsSpu lockByCode(String spuCode);

    /**
     * 同步聚合的可编辑属性和规格差异，保留已有规格主键与历史成交快照。
     *
     * @param model 同一事务内锁定后修改的商品
     * @return 重新加载后包含最新审计信息的商品
     */
    GoodsSpu replace(GoodsSpu model);

    /**
     * 在当前租户内逻辑删除商品及其全部有效规格。
     *
     * @param model 已锁定的商品
     */
    void deleteGoods(GoodsSpu model);
}
