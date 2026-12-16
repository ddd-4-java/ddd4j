package io.ddd4j.sample.infrastructure.panache.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.infrastructure.CatalogWrites;
import io.ddd4j.sample.infrastructure.SkuChanges;
import io.ddd4j.sample.infrastructure.panache.entity.GoodsSkuEntity;
import io.ddd4j.sample.infrastructure.panache.entity.GoodsSpuEntity;
import io.ddd4j.sample.infrastructure.panache.repository.PanacheGoodsSpuRepository;

import javax.persistence.EntityManager;
import javax.persistence.LockModeType;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Panache 的 GoodsSpu 聚合仓储。主表使用框架的租户绑定，子项在同一持久化上下文中写入。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class PanacheGoodsSpuRepositoryImpl
        extends BaseRepositoryImpl<GoodsSpu, GoodsSpuEntity, GoodsSpuQuery, Long>
        implements PanacheGoodsSpuRepository {

    private EntityManager manager() {
        return rows.getEntityManager();
    }

    @Override
    public GoodsSpu toModel(GoodsSpuEntity row) {
        return row.restore(row.getSkus().stream().map(GoodsSkuEntity::restore).collect(ImmutableList.toImmutableList()));
    }

    @Override
    public GoodsSpuEntity toPersistenceObject(GoodsSpu model) {
        GoodsSpuEntity row = new GoodsSpuEntity();
        row.copyFrom(model);
        row.setId(model.id());
        return row;
    }

    @Override
    public GoodsSpu save(GoodsSpu model) {
        if (Objects.nonNull(model.id()) || !tenant().equals(model.getTenantId())) {
            throw new IllegalArgumentException("只允许在当前租户新增聚合");
        }
        GoodsSpuEntity parent = insertData(toPersistenceObject(model));
        for (GoodsSku item : model.getSkus()) {
            GoodsSkuEntity row = new GoodsSkuEntity();
            row.copyFrom(item, parent.getId());
            manager().persist(row);
        }
        manager().flush();
        manager().detach(parent);
        return findById(parent.getId()).get();
    }

    @Override
    public GoodsSpu findByCode(String spuCode) {
        return findFirst(new GoodsSpuQuery(tenant(), spuCode)).get();
    }

    private String tenant() {
        return tenantId;
    }

    @Override
    public GoodsSkuOffer findOffer(long shopId, String skuCode) {
        Object[] row = (Object[]) manager().createNativeQuery("SELECT s.id, g.spu_name, s.sku_name, s.sale_price_cent\n" +
                        "FROM goods_sku s JOIN goods_spu g ON g.tenant_id=s.tenant_id AND g.id=s.spu_id\n" +
                        "WHERE s.tenant_id=:tenant AND s.sku_code=:sku AND s.deleted=0 AND g.deleted=0\n" +
                        "AND g.is_on_sale=1 AND s.stock_mode='UNLIMITED' AND s.sale_price_cent IS NOT NULL\n" +
                        "AND JSON_CONTAINS(g.applicable_shop_ids, JSON_QUOTE(CAST(:shop AS CHAR)))\n" +
                        "FOR SHARE\n").setParameter("tenant", tenant()).setParameter("sku", skuCode)
                .setParameter("shop", shopId).getResultList().stream().findFirst().get();
        return new GoodsSkuOffer(((Number) row[0]).longValue(), (String) row[1],
                (String) row[2], ((Number) row[3]).longValue());
    }

    /**
     * 在当前持久化上下文中对租户可见的商品主行加排他锁。
     *
     * @param code 商品业务编号
     * @return 持锁的商品实体
     */
    private GoodsSpuEntity lockRow(String code) {
        GoodsSpuEntity row = manager().createQuery("select g from GoodsSpuEntity g\n" +
                        "where g.tenantId = :tenant and g.spuCode = :code and g.deleted = 0\n", GoodsSpuEntity.class).setParameter("tenant", tenant()).setParameter("code", code)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList().stream().findFirst().get();
        if (manager().getEntityManagerFactory().getPersistenceUnitUtil().isLoaded(row, "skus")) {
            row.getSkus().forEach(manager()::detach);
        }
        manager().refresh(row, LockModeType.PESSIMISTIC_WRITE);
        return row;
    }

    /**
     * 复用父行的事务锁读取规格，避免读取先前分页查询建立的旧快照。
     *
     * @param parent 当前事务已锁定的商品主行
     */
    private List<GoodsSkuEntity> lockSkus(GoodsSpuEntity parent) {
        return manager().createQuery("select s from GoodsSkuEntity s\n" +
                        "where s.tenantId = :tenant and s.spuId = :parent and s.deleted = 0 order by s.id\n", GoodsSkuEntity.class).setParameter("tenant", tenant()).setParameter("parent", parent.getId())
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
    }

    /**
     * 在宿主事务内持有商品主行写锁，连同有效规格恢复聚合。
     *
     * @param spuCode 当前租户的商品编码
     * @return 持锁的商品聚合
     */
    @Override
    public GoodsSpu lockByCode(String spuCode) {
        GoodsSpuEntity parent = lockRow(spuCode);
        return parent.restore(lockSkus(parent).stream().map(GoodsSkuEntity::restore).collect(ImmutableList.toImmutableList()));
    }

    /**
     * 在持久化上下文中合并规格差异，刷新后重读主行和有效关联。
     *
     * @param model 经领域操作修改的已锁定商品
     * @return 重新查询的商品，包含新规格主键和审计信息
     */
    @Override
    public GoodsSpu replace(GoodsSpu model) {
        GoodsSpuEntity parent = lockRow(model.getSpuCode());
        List<GoodsSkuEntity> skus = lockSkus(parent);
        SkuChanges changes = new SkuChanges(parent.restore(skus.stream().map(GoodsSkuEntity::restore).collect(ImmutableList.toImmutableList())), model);
        Map<Long, GoodsSkuEntity> children = skus.stream()
                .collect(Collectors.toMap(GoodsSkuEntity::getId, Function.identity()));
        parent.copyFrom(model);
        parent.markEdited();
        for (GoodsSku item : changes.getUpdated()) {
            children.get(item.id()).copyFrom(item, parent.getId());
        }
        changes.getRemoved().forEach(id -> children.get(id).markDeleted());
        for (GoodsSku item : changes.getInserted()) {
            GoodsSkuEntity row = new GoodsSkuEntity();
            row.copyFrom(item, parent.getId());
            manager().persist(row);
        }
        manager().flush();
        // 只读关联不会自动反映子行增删，重读恢复数据库生成的主键和审计时间。
        manager().detach(parent);
        return findById(model.id()).get();
    }

    /**
     * 校验租户和商品标识，在同一事务内逻辑删除主行及有效规格。
     *
     * @param model 已锁定的商品聚合
     */
    @Override
    public void deleteGoods(GoodsSpu model) {
        GoodsSpuEntity parent = lockRow(model.getSpuCode());
        List<GoodsSkuEntity> skus = lockSkus(parent);
        SkuChanges.requireIdentity(parent.restore(skus.stream().map(GoodsSkuEntity::restore).collect(ImmutableList.toImmutableList())), model);
        skus.forEach(GoodsSkuEntity::markDeleted);
        parent.markDeleted();
        manager().flush();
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
    public void deleteById(Long id) {
        removeById(id);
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
