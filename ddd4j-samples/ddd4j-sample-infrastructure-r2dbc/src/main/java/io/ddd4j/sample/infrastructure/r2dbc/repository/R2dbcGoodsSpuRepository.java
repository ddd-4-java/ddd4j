package io.ddd4j.sample.infrastructure.r2dbc.repository;

import io.ddd4j.data.r2dbc.repository.R2dbcAggregateRepository;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.goods.repository.ReactiveGoodsSpuRepository;
import io.ddd4j.sample.infrastructure.r2dbc.entity.GoodsSpuPO;

/**
 * R2DBC 的商品建档与门店报价仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface R2dbcGoodsSpuRepository extends ReactiveGoodsSpuRepository,
        R2dbcAggregateRepository<GoodsSpu, GoodsSpuPO, GoodsSpuQuery, Long> {
}
