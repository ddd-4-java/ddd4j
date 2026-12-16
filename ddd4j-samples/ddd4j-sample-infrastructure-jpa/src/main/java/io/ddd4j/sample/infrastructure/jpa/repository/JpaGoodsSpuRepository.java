package io.ddd4j.sample.infrastructure.jpa.repository;

import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.infrastructure.jpa.entity.GoodsSpuEntity;

/**
 * JPA 的商品建档与门店报价仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface JpaGoodsSpuRepository extends GoodsSpuRepository,
        JpaAggregateRepository<GoodsSpu, GoodsSpuEntity, GoodsSpuQuery, Long> {
}
