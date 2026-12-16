package io.ddd4j.sample.infrastructure;

import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 商品和订单的条件写入必须先验证业务范围，再逐个走聚合写入。
 * 直接让单表仓储执行条件更新会丢弃规格差异，或将一个聚合的内容覆盖到其他主键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogWrites {

    private CatalogWrites() {
    }

    /**
     * 租户和删除标记只用于可见性判定，不能作为本次修改的唯一条件。
     *
     * @param query 由声明式字段或查询表达式构造的写入条件
     */
    public static void requireFilter(Query<?> query) {
        if (Objects.isNull(query)) {
            throw new IllegalArgumentException("条件写入必须指定业务筛选范围");
        }
        query.requireEntityQuery();
        List<LambdaCondition> alternatives = query.getOrConditions();
        if (query.getWhereConditions().stream().noneMatch(CatalogWrites::businessFilter)
                && (alternatives.isEmpty() || !alternatives.stream().allMatch(CatalogWrites::businessFilter))) {
            throw new IllegalArgumentException("条件写入必须指定业务筛选范围");
        }
    }

    private static boolean businessFilter(LambdaCondition condition) {
        return !"tenantId".equals(condition.property()) && !"deleted".equals(condition.property());
    }

    /**
     * 仅当目标聚合也满足条件时才提交变更。聚合中的主键和子项属于同一个业务对象。
     *
     * @param repository 本次事务中的仓储
     * @param target     经过领域操作的持久化聚合
     * @param query      额外的业务条件
     * @param <M>        聚合根类型
     * @return 当前主键是否命中并成功写入
     */
    public static <M extends AggregateRoot<Long>> boolean update(Repository<M, Long> repository,
                                                                 M target, Query<M> query) {
        requireFilter(query);
        if (Objects.isNull(target.id()) || repository.findList(query).stream()
                .noneMatch(row -> target.id().equals(row.id()))) {
            return false;
        }
        return Objects.nonNull(repository.updateById(target));
    }

    /**
     * 按当前租户和业务条件加载完整商品，逐个验证版本并同步删除规格。
     *
     * @param repository 商品仓储
     * @param query      业务筛选条件
     * @return 是否删除了至少一个商品
     */
    public static boolean deleteMatching(GoodsSpuRepository repository, Query<GoodsSpu> query) {
        requireFilter(query);
        List<GoodsSpu> matches = repository.findList(query);
        matches.forEach(repository::deleteGoods);
        return !matches.isEmpty();
    }

    /**
     * 使用当前事务的可见性和聚合删除语义，重复主键只计一次。
     *
     * @param repository 商品仓储
     * @param ids        待删除的商品主键
     * @return 实际删除的商品数
     */
    public static int deleteByIds(GoodsSpuRepository repository, Collection<Long> ids) {
        if (Objects.isNull(ids) || ids.isEmpty()) {
            return 0;
        }
        List<GoodsSpu> matches = repository.findByIds(ids.stream().distinct().collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList)));
        matches.forEach(repository::deleteGoods);
        return matches.size();
    }
}
