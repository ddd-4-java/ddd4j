package io.ddd4j.data.panache.repository.impl;

import java.util.Collections;
import java.util.stream.Collectors;
import lombok.val;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.panache.entity.TenantAwareEntity;
import io.ddd4j.data.panache.repository.PanacheAggregateRepository;
import io.ddd4j.data.jpa.repository.internal.JpaConditionalUpdate;
import io.ddd4j.data.jpa.repository.internal.JpaCriteriaQueries;
import io.ddd4j.kit.lang.BeanKit;
import io.ddd4j.kit.lang.ReflectKit;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import javax.persistence.criteria.CriteriaBuilder;
import javax.persistence.criteria.Predicate;
import javax.persistence.criteria.Root;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 普通业务表的 Panache 仓储基类。实体映射和事务沿用宿主的 Panache 仓储。
 * 聚合和实体有同名 JavaBean 属性时可直接继承，自定义聚合命名或构造时覆盖转换方法。
 *
 * @param <M> 领域聚合
 * @param <P> 持久化实体
 * @param <Q> 默认查询类型
 * @param <ID> 主键类型
 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<M extends AggregateRoot<ID>, P extends TenantAwareEntity,
        Q extends Query<M>, ID extends Serializable> extends PanacheAggregateRepository<M, P, Q, ID> {

    /** 由宿主在当前事务内绑定行仓储。 */
    protected BaseRepositoryImpl() {
    }

    /**
     * @param <M> 聚合类型
     * @param <P> Panache 实体类型
     * @param <ID> 实体主键
     * @param <R> 空业务仓储或覆写 fill 的仓储子类
     * @param repositoryType 具有无参构造器的仓储
     * @param rows 宿主提供的 Panache 行仓储
     * @param tenantId 当前租户
     * @return 绑定在当前事务资源上的仓储
     */
    public static <M extends AggregateRoot<ID>, P extends TenantAwareEntity, ID extends Serializable,
            R extends BaseRepositoryImpl<M, P, ?, ID>> R bind(Class<R> repositoryType, PanacheRepositoryBase<P, ID> rows,
                                                            String tenantId) {
        R repository = ReflectKit.newInstance(repositoryType);
        BaseRepositoryImpl<M, P, ?, ID> base = repository;
        val entity = rows.getEntityManager().getMetamodel().entity(base.persistenceObjectClass);
        String idProperty = entity.getId(entity.getIdType().getJavaType()).getName();
        base.bindRows(rows, idProperty, tenantId);
        return repository;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<M> findFirst(Query<M> query) {
        return read(query, 0, 1, false).stream().findFirst();
    }

    /** {@inheritDoc} */
    @Override
    public List<M> findList(Query<M> query) {
        return read(query, 0, -1, false);
    }

    /** {@inheritDoc} */
    @Override
    public Page<M> page(Query<M> query) {
        long current = Math.max(1L, query.getCurrent());
        long size = query.getSize();
        val page = read(query, size < 0 ? 0 : Math.multiplyExact(current - 1, size), size, size >= 0);
        return Page.succeed(page, count(query), current, size);
    }

    /** {@inheritDoc} */
    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<M> query) {
        query.requireEntityQuery();
        return JpaConditionalUpdate.apply(rows.getEntityManager(), persistenceObjectClass, modelClass.cast(aggregate), query,
                (cb, root) -> predicates(cb, root, query));
    }

    /** {@inheritDoc} */
    @Override
    public long count(Query<M> query) {
        query.requireEntityQuery();
        return JpaCriteriaQueries.count(rows.getEntityManager(), persistenceObjectClass, (cb, root) -> predicates(cb, root, query));
    }

    /** {@inheritDoc} */
    @Override
    public List<Map<String, Object>> maps(Query<M> query) {
        if (!query.hasProjections()) {
            return super.maps(query);
        }
        val manager = rows.getEntityManager();
        return JpaCriteriaQueries.project(manager, persistenceObjectClass, query,
                name -> JpaCriteriaQueries.property(manager, modelClass, persistenceObjectClass, name),
                this::mappedProperty, (cb, root) -> predicates(cb, root, query));
    }

    private List<M> read(Query<M> query, long offset, long limit, boolean paged) {
        val records = JpaCriteriaQueries.rows(rows.getEntityManager(), persistenceObjectClass, query, this::mappedProperty,
                (cb, root) -> predicates(cb, root, query), offset, limit, paged).stream().map(this::toModel).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        if (!records.isEmpty() && query.shouldFill()) {
            fill(query, records);
        }
        return records;
    }

    private List<Predicate> predicates(CriteriaBuilder cb, Root<P> root, Query<M> query) {
        val predicates = new ArrayList<Predicate>();
        predicates.add(cb.equal(root.get("tenantId"), tenantId));
        predicates.add(cb.equal(root.get("deleted"), (byte) 0));
        JpaCriteriaQueries.filter(cb, root, predicates, query, this::mappedProperty);
        return predicates;
    }

    private String mappedProperty(LambdaCondition condition) {
        condition.propertyRef().requireCompatible(modelClass, persistenceObjectClass);
        return condition.propertyRef().isPersistence() ? condition.property()
                : JpaCriteriaQueries.property(rows.getEntityManager(), modelClass, persistenceObjectClass, condition.property());
    }

    /**
     * @param rows 宿主装配的 Panache 仓储
     * @param idProperty 实体主键属性名
     * @param tenantId 当前业务租户
     * @param modelClass 聚合类型，默认转换要求可无参构造
     * @param persistenceObjectClass 实体类型，默认转换要求可无参构造
     */
    protected BaseRepositoryImpl(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId,
                                 Class<M> modelClass, Class<P> persistenceObjectClass) {
        super(rows, idProperty, tenantId, modelClass, persistenceObjectClass);
    }

    /** {@inheritDoc} */
    @Override
    protected void applyUpdate(M aggregate, P row) {
        copyWritableProperties(toPersistenceObject(aggregate), row);
    }

    /**
     * @param aggregate 待写入的聚合
     * @return 符合业务实体属性映射的对象
     */
    @Override
    public P toPersistenceObject(M aggregate) {
        return BeanKit.copy(aggregate, persistenceObjectClass);
    }

    /** {@inheritDoc} */
    @Override
    public M toModel(P row) {
        return BeanKit.copy(row, modelClass);
    }
}
