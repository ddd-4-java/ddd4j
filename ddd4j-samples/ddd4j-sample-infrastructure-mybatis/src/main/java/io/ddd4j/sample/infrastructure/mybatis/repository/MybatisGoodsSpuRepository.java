package io.ddd4j.sample.infrastructure.mybatis.repository;

import io.ddd4j.data.mybatis.repository.MybatisAggregateRepository;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.infrastructure.mybatis.entity.GoodsSpuPO;
import io.ddd4j.sample.infrastructure.mybatis.mapper.GoodsSpuMapper;

/**
 * MyBatis 的商品建档与门店报价仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisGoodsSpuRepository extends GoodsSpuRepository,
        MybatisAggregateRepository<GoodsSpuMapper, GoodsSpu, GoodsSpuPO, GoodsSpuQuery, Long> {
}
