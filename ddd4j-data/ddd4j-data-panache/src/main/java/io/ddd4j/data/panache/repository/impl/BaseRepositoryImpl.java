package io.ddd4j.data.panache.repository.impl;

import lombok.val;
import java.util.Collections;
import java.util.stream.Collectors;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.jpa.entity.TenantAuditedRow;
import io.ddd4j.data.jpa.repository.internal.JpaConditionalUpdate;
import io.ddd4j.data.jpa.repository.internal.JpaCriteriaQueries;
import io.ddd4j.data.panache.entity.TenantAwareEntity;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import io.ddd4j.kit.lang.BeanKit;
import io.ddd4j.kit.lang.ReflectKit;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import javax.persistence.EntityManager;
import javax.persistence.criteria.CriteriaBuilder;
import javax.persistence.criteria.Predicate;
import javax.persistence.criteria.Root;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
import java.util.*;

/**
 * 普通业务表的 Panache 仓储基类。实体映射和事务沿用宿主的 Panache 仓储。
 * 聚合和实体有同名 JavaBean 属性时可直接继承，自定义聚合命名或构造时覆盖转换方法。
 *
 * @param <M>  领域聚合
 * @param <P>  持久化实体
 * @param <Q>  默认查询类型
 * @param <ID> 主键类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<M extends AggregateRoot<ID>, P extends TenantAuditedRow,
        Q extends Query<M>, ID extends Serializable> extends AbstractPanacheAggregateRepository<M, P, Q, ID> {

    /**
     * 创建按专用协议读写的仓储。仅登记类型，禁止把事务资源注册为全局业务仓储。
     *
     * @param scope 专用存储的作用域
     */
    protected BaseRepositoryImpl(Scope scope) {
        super(scope);
        if (isStorageRepository()) {
            registerToRegistry();
        }
    }

    /**
     * 由宿主在当前事务内绑定行仓储。
     */
    protected BaseRepositoryImpl() {
    }

    /**
     * 绑定聚合仓储读写业务行所需的持久化组件。
     *
     * @param rows                   宿主装配的 Panache 仓储
     * @param idProperty             实体主键属性名
     * @param tenantId               当前业务租户
     * @param modelClass             聚合类型，默认转换要求可无参构造
     * @param persistenceObjectClass 实体类型，默认转换要求可无参构造
     */
    protected BaseRepositoryImpl(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId,
                                 Class<M> modelClass, Class<P> persistenceObjectClass) {
        super(rows, idProperty, tenantId, modelClass, persistenceObjectClass);
    }

    /**
     * 为业务仓储子类绑定 Panache 行仓储和租户。
     *
     * @param <M>            聚合类型
     * @param <P>            Panache 实体类型
     * @param <ID>           实体主键
     * @param <R>            空业务仓储或覆写 fill 的仓储子类
     * @param repositoryType 具有无参构造器的仓储
     * @param rows           宿主提供的 Panache 行仓储
     * @param tenantId       当前租户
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

    /**
     * 使用调用方给定的持久化上下文写入专用行，保留复合主键或数据库生成主键。
     *
     * @param manager 当前事务的实体管理器
     * @param row     事件或消息行
     * @return 已加入持久化上下文的实体
     */
    protected final P insertData(EntityManager manager, P row) {
        PanacheTransactions.requireJoined(manager, "An active transaction is required");
        manager.persist(Objects.requireNonNull(row, "row"));
        return row;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<M> findFirst(Query<M> query) {
        requireBusinessCrud();
        return read(query, 0, 1, false).stream().findFirst();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<M> findList(Query<M> query) {
        requireBusinessCrud();
        return read(query, 0, -1, false);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Page<M> page(Query<M> query) {
        requireBusinessCrud();
        long current = Math.max(1L, query.getCurrent());
        long size = query.getSize();
        val page = read(query, size < 0 ? 0 : Math.multiplyExact(current - 1, size), size, size >= 0);
        return Page.succeed(page, count(query), current, size);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<M> query) {
        requireBusinessCrud();
        query.requireEntityQuery();
        return JpaConditionalUpdate.apply(rows.getEntityManager(), persistenceObjectClass, modelClass.cast(aggregate), query,
                (cb, root) -> predicates(cb, root, query));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long count(Query<M> query) {
        requireBusinessCrud();
        query.requireEntityQuery();
        return JpaCriteriaQueries.count(rows.getEntityManager(), persistenceObjectClass, (cb, root) -> predicates(cb, root, query));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Map<String, Object>> maps(Query<M> query) {
        requireBusinessCrud();
        if (!query.hasProjections()) {
            return super.maps(query);
        }
        val manager = rows.getEntityManager();
        return JpaCriteriaQueries.project(manager, persistenceObjectClass, query,
                name -> JpaCriteriaQueries.property(manager, modelClass, persistenceObjectClass, name),
                this::mappedProperty, (cb, root) -> predicates(cb, root, query));
    }

    /**
     * 按可见性和查询条件读取数据并映射为聚合。
     *
     * @param query  业务查询对象
     * @param offset 跳过的记录数
     * @param limit  本次最多读取的记录数
     * @param paged  是否应用分页边界
     * @return 符合筛选与分页要求的聚合列表
     */
    private List<M> read(Query<M> query, long offset, long limit, boolean paged) {
        val records = JpaCriteriaQueries.rows(rows.getEntityManager(), persistenceObjectClass, query, this::mappedProperty,
                (cb, root) -> predicates(cb, root, query), offset, limit, paged).stream().map(this::toModel).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        if (!records.isEmpty() && query.shouldFill()) {
            fill(query, records);
        }
        return records;
    }

    /**
     * 组合行可见性约束和业务查询条件。
     *
     * @param cb    用于构造查询谓词的 Criteria 构建器
     * @param root  当前查询的实体根节点
     * @param query 业务查询对象
     * @return 用于筛选实体的谓词列表
     */
    private List<Predicate> predicates(CriteriaBuilder cb, Root<P> root, Query<M> query) {
        val predicates = new ArrayList<Predicate>();
        predicates.add(cb.equal(root.get("tenantId"), tenantId));
        predicates.add(cb.equal(root.get("deleted"), (byte) 0));
        JpaCriteriaQueries.filter(cb, root, predicates, query, this::mappedProperty);
        return predicates;
    }

    /**
     * 解析条件中引用的实体属性。
     *
     * @param condition 待转换的领域查询条件
     * @return 可在查询根节点上访问的属性名
     */
    private String mappedProperty(LambdaCondition condition) {
        condition.propertyRef().requireCompatible(modelClass, persistenceObjectClass);
        return condition.propertyRef().isPersistence() ? condition.property()
                : JpaCriteriaQueries.property(rows.getEntityManager(), modelClass, persistenceObjectClass, condition.property());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected void applyUpdate(M aggregate, P row) {
        copyWritableProperties(toPersistenceObject(aggregate), row);
    }

    /**
     * 复制聚合的业务属性以供仓储写入。
     *
     * @param aggregate 待写入的聚合
     * @return 符合业务实体属性映射的对象
     */
    @Override
    public P toPersistenceObject(M aggregate) {
        return BeanKit.copy(aggregate, persistenceObjectClass);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public M toModel(P row) {
        return BeanKit.copy(row, modelClass);
    }
}
