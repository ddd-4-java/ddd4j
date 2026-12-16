package io.ddd4j.sample.infrastructure.mybatisplus.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.infrastructure.CatalogRows;
import io.ddd4j.sample.infrastructure.CatalogWrites;
import io.ddd4j.sample.infrastructure.SkuChanges;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.GoodsSkuPO;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.GoodsSpuPO;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.GoodsSkuMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.GoodsSpuMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.repository.MybatisPlusGoodsSpuRepository;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * MyBatis-Plus 持久化 GoodsSpu。主表 CRUD 复用基础仓储，子项与主表共用当前事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusGoodsSpuRepositoryImpl
        extends BaseRepositoryImpl<GoodsSpuMapper, GoodsSpu, GoodsSpuPO, GoodsSpuQuery, Long>
        implements MybatisPlusGoodsSpuRepository {
    /**
     * 当前 SqlSession 绑定的明细映射器，随主表仓储一起释放。
     */
    private final GoodsSkuMapper details;
    /**
     * 当前交易的唯一租户，锁定查询始终绑定此值。
     */
    private final String tenant;

    /**
     * 裸会话的 Mapper 只能在本次事务内使用。
     *
     * @param mapper  主表 Mapper
     * @param details 与主表共享会话的明细 Mapper
     * @param tenant  当前交易的租户编号
     */
    public MybatisPlusGoodsSpuRepositoryImpl(GoodsSpuMapper mapper, GoodsSkuMapper details, String tenant) {
        super(Scope.SCOPED);
        this.details = details;
        this.tenant = tenant;
        setBaseMapper(mapper);
    }

    @Override
    public GoodsSpuPO toPersistenceObject(GoodsSpu model) {
        GoodsSpuPO row = new GoodsSpuPO();
        row.copyFrom(model);
        row.setId(model.id());
        if (Objects.isNull(model.id())) {
            row.setCreatedBy(CatalogRows.operatorId());
        } else {
            row.setUpdatedBy(CatalogRows.operatorId());
        }
        return row;
    }

    @Override
    public GoodsSpu toModel(GoodsSpuPO row) {
        return convert(ImmutableList.of(row)).get(0);
    }

    @Override
    protected List<GoodsSpu> convert(List<GoodsSpuPO> rows) {
        if (rows.isEmpty()) {
            return ImmutableList.of();
        }
        List<Long> ids = rows.stream().map(GoodsSpuPO::getId).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        Map<Long, List<GoodsSku>> children = details.children(ids).stream().collect(Collectors.groupingBy(
                GoodsSkuPO::getSpuId, Collectors.mapping(GoodsSkuPO::restore, Collectors.toList())));
        return rows.stream().map(row -> row.restore(children.getOrDefault(row.getId(), ImmutableList.of()))).collect(ImmutableList.toImmutableList());
    }

    @Override
    public GoodsSpu save(GoodsSpu model) {
        if (Objects.nonNull(model.id()) || !tenant.equals(model.getTenantId())) {
            throw new IllegalArgumentException("只允许在当前租户新增聚合");
        }
        GoodsSpuPO parent = insertData(toPersistenceObject(model));
        for (GoodsSku item : model.getSkus()) {
            GoodsSkuPO row = new GoodsSkuPO();
            row.copyFrom(item, parent.getId());
            row.setCreatedBy(CatalogRows.operatorId());
            details.insert(row);
        }
        return findById(parent.getId()).get();
    }

    @Override
    public GoodsSpu findByCode(String spuCode) {
        return findFirst(new GoodsSpuQuery(tenant, spuCode)).get();
    }

    @Override
    public GoodsSkuOffer findOffer(long shopId, String skuCode) {
        return Optional.ofNullable(getBaseMapper().offer(tenant, shopId, skuCode)).get();
    }

    /**
     * 在宿主事务内持有商品主行写锁，连同有效规格恢复聚合。
     *
     * @param spuCode 当前租户的商品编码
     * @return 持锁的商品聚合
     */
    @Override
    public GoodsSpu lockByCode(String spuCode) {
        GoodsSpuPO parent = Optional.ofNullable(getBaseMapper().lockByCode(tenant, spuCode)).get();
        // JSqlParser 4.9 会把锁子句移至排序之前。保留租户拦截和行锁，锁定后按规格主键还原。
        return parent.restore(details.lockChildren(tenant, parent.getId()).stream()
                .sorted(Comparator.comparing(GoodsSkuPO::getId))
                .map(GoodsSkuPO::restore).collect(ImmutableList.toImmutableList()));
    }

    /**
     * 复用基础仓储更新商品主行，再由规格映射器写入差异。
     *
     * @param model 经领域操作修改的已锁定商品
     * @return 重新查询的商品，包含新规格主键和审计信息
     */
    @Override
    public GoodsSpu replace(GoodsSpu model) {
        SkuChanges changes = new SkuChanges(lockByCode(model.getSpuCode()), model);
        updateDataById(model.id(), toPersistenceObject(model)).get();
        long operator = CatalogRows.operatorId();
        for (GoodsSku item : changes.getUpdated()) {
            GoodsSkuPO row = new GoodsSkuPO();
            row.copyFrom(item, model.id());
            row.setId(item.id());
            row.setUpdatedBy(operator);
            if (details.updateSku(row) != 1) {
                throw new NoSuchElementException("规格不存在");
            }
        }
        for (Long id : changes.getRemoved()) {
            if (details.removeSku(tenant, model.id(), id, operator) != 1) {
                throw new NoSuchElementException("规格不存在");
            }
        }
        for (GoodsSku item : changes.getInserted()) {
            GoodsSkuPO row = new GoodsSkuPO();
            row.copyFrom(item, model.id());
            row.setCreatedBy(operator);
            details.insert(row);
        }
        return findById(model.id()).get();
    }

    /**
     * 校验租户和商品标识，在同一事务内逻辑删除主行及有效规格。
     *
     * @param model 已锁定的商品聚合
     */
    @Override
    public void deleteGoods(GoodsSpu model) {
        SkuChanges.requireIdentity(lockByCode(model.getSpuCode()), model);
        long operator = CatalogRows.operatorId();
        details.removeSku(tenant, model.id(), null, operator);
        if (getBaseMapper().removeGoods(tenant, model.id(), operator) != 1) {
            throw new NoSuchElementException("商品不存在");
        }
    }

    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<GoodsSpu> query) {
        return CatalogWrites.update(this, (GoodsSpu) aggregate, query);
    }

    @Override
    public int updateBatchById(Collection<GoodsSpu> models) {
        if (Objects.isNull(models) || models.isEmpty()) {
            return 0;
        }
        return (int) ImmutableList.copyOf(models).stream().map(this::updateById).filter(Objects::nonNull).count();
    }

    @Override
    public List<GoodsSpu> saveBatch(Collection<GoodsSpu> models) {
        return Objects.isNull(models) ? ImmutableList.of() : ImmutableList.copyOf(models).stream().map(this::save).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    @Override
    public int insertOrUpdateBatch(Collection<GoodsSpu> models) {
        if (Objects.isNull(models) || models.isEmpty()) {
            return 0;
        }
        return (int) ImmutableList.copyOf(models).stream().map(this::insertOrUpdate).filter(Objects::nonNull).count();
    }

    @Override
    public GoodsSpu updateById(GoodsSpu model) {
        return replace(model);
    }

    @Override
    public void delete(GoodsSpu model) {
        deleteGoods(model);
    }

    @Override
    public boolean removeById(Long id) {
        if (Objects.isNull(id)) {
            return false;
        }
        return findById(id).map(model -> {
            deleteGoods(model);
            return true;
        }).orElse(false);
    }

    @Override
    public int deleteByIds(Collection<Long> ids) {
        return CatalogWrites.deleteByIds(this, ids);
    }

    @Override
    public boolean deleteByQuery(Query<GoodsSpu> query) {
        return CatalogWrites.deleteMatching(this, query);
    }
}
