package io.ddd4j.sample.infrastructure.mybatisplus.repository;

import io.ddd4j.data.mybatisplus.repository.MybatisAggregateRepository;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.GoodsSpuPO;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.GoodsSpuMapper;

/**
 * MyBatis-Plus 的商品建档与门店报价仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisPlusGoodsSpuRepository extends GoodsSpuRepository,
        MybatisAggregateRepository<GoodsSpuMapper, GoodsSpu, GoodsSpuPO, GoodsSpuQuery, Long> {
}
