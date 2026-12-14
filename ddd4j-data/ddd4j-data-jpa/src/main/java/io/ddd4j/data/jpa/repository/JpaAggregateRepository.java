/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.data.jpa.repository;

import io.ddd4j.core.api.Page;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.AbstractAggregateRepository;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.data.jpa.repository.internal.JpaCriteriaQueries;
import io.ddd4j.kit.lang.BeanKit;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.*;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
import java.lang.reflect.AnnotatedElement;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 标准 Jakarta Persistence 聚合仓储适配器。
 *
 * <p>业务 Query 只引用领域模型属性，本适配器将 ORM 无关的
 * {@link LambdaCondition} 编译为 JPA Criteria。实现只依赖 Jakarta
 * Persistence API，不依赖 Hibernate、Spring Data 或 Quarkus Panache。
 *
 * @param <M>  聚合根类型
 * @param <P>  JPA 持久化对象类型
 * @param <Q> 默认查询类型
 * @param <ID> 聚合根标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 4.0.0
 */
@Slf4j
public abstract class JpaAggregateRepository<M extends AggregateRoot<?>, P, Q extends Query<M>, ID extends Serializable>
        extends AbstractAggregateRepository<M, P, Q, ID>
        implements AggregateCrudRepository<M, ID>, Serializable {

    /**
     * JPA 实体管理器。
     */
    protected EntityManager entityManager;

    /** 事务工厂绑定实体管理器和租户后再登记类型。 */
    protected JpaAggregateRepository() {
    }

    /**
     * 创建聚合仓储并注册领域模型类型。
     *
     * @param entityManager    JPA 实体管理器
     * @param modelClass       领域模型类型
     * @param persistenceObjectClass 持久化对象类型
     */
    protected JpaAggregateRepository(EntityManager entityManager, Class<M> modelClass, Class<P> persistenceObjectClass) {
        super(Scope.GLOBAL, modelClass, persistenceObjectClass);
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
        registerToRegistry();
    }

    /**
     * 允许已加入的托管事务或活动的资源本地事务。仅支持 JTA 的调用方需单独检查是否加入事务。
     * @param entityManager 当前工作单元
     * @param message 缺少事务时的诊断信息
     */
    public static void requireTransaction(EntityManager entityManager, String message) {
        Objects.requireNonNull(entityManager, "entityManager must not be null");
        if (!hasActiveBusinessTransaction(entityManager)) {
            throw new IllegalStateException(message);
        }
    }

    private static boolean hasActiveBusinessTransaction(EntityManager entityManager) {
        if (entityManager.isJoinedToTransaction()) {
            return true;
        }
        try {
            return entityManager.getTransaction().isActive();
        } catch (IllegalStateException exception) {
            return false;
        }
    }

    /**
     * 只提交自己开启的事务。检测到宿主事务时，在执行任何写入之前拒绝操作。
     * @param entityManager 未开启本地事务的实体管理器
     * @param conflict 活动事务与当前操作冲突时的诊断信息
     * @param action 本次独立操作
     * @param <T> 返回类型
     * @return 提交成功后的结果
     */
    public static <T> T executeIndependent(EntityManager entityManager, String conflict, Supplier<T> action) {
        Objects.requireNonNull(entityManager, "entityManager must not be null");
        Objects.requireNonNull(action, "action must not be null");
        EntityTransaction transaction = entityManager.getTransaction();
        if (transaction.isActive()) {
            throw new IllegalStateException(conflict);
        }
        try {
            transaction.begin();
            T result = action.get();
            transaction.commit();
            return result;
        } catch (RuntimeException | Error failure) {
            try {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
            } catch (RuntimeException | Error cleanup) {
                if (failure != cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    /**
     * 按主键读取领域对象或持久化记录。
     *
     * <p>JPA 实现调用 <code>Optional.empty()</code>。</p>
     *
     * @param id 聚合根标识
     * @return 实际返回<code>Optional.empty()</code>
     */
    @Override
    public Optional<M> findById(ID id) {
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        return Optional.ofNullable(entityManager.find(persistenceObjectClass, id)).map(this::toModel);
    }

    /**
     * 新增聚合；生成的主键由当前持久化上下文回填。
     *
     * @param aggregate 待持久化的聚合
     * @return 带主键的新聚合
     */
    @Override
    public M save(M aggregate) {
        P row = toPersistenceObject(Objects.requireNonNull(aggregate, "aggregate"));
        entityManager.persist(row);
        return toModel(row);
    }

    @Override
    public M updateById(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        if (Objects.isNull(aggregate.id()) || Objects.isNull(entityManager.find(
                persistenceObjectClass, aggregate.id(), LockModeType.PESSIMISTIC_WRITE))) {
            return null;
        }
        return toModel(entityManager.merge(toPersistenceObject(aggregate)));
    }

    @Override
    public M insertOrUpdate(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        if (Objects.isNull(aggregate.id())) {
            return save(aggregate);
        }
        M updated = updateById(aggregate);
        if (Objects.nonNull(updated)) {
            return updated;
        }
        boolean generated = entityManager.getMetamodel().entity(persistenceObjectClass).getSingularAttributes().stream()
                .anyMatch(attribute -> attribute.isId() && ((AnnotatedElement) attribute.getJavaMember())
                        .isAnnotationPresent(GeneratedValue.class));
        if (generated) {
            throw new IllegalStateException("Aggregate identity is not visible");
        }
        return save(aggregate);
    }

    /**
     * 按主键删除记录。
     *
     * <p>JPA 实现调用 <code>entityManager.find(persistenceObjectClass, id)</code>。</p>
     *
     * @param id 聚合根标识
     */
    @Override
    public void deleteById(ID id) {
        removeById(id);
    }

    @Override
    public boolean removeById(ID id) {
        P row = Objects.isNull(id) ? null : entityManager.find(persistenceObjectClass, id);
        if (Objects.isNull(row)) {
            return false;
        }
        entityManager.remove(row);
        return true;
    }

    /**
     * 批量读取指定主键对应的记录。
     *
     * <p>JPA 实现调用 <code>ids.isEmpty()</code>。</p>
     *
     * @param ids 聚合根标识集合
     * @return 与给定主键相匹配的记录
     */
    @Override
    public List<M> findByIds(Collection<ID> ids) {
        if (Objects.isNull(ids) || ids.isEmpty()) {
            return List.of();
        }
        var entity = entityManager.getMetamodel().entity(persistenceObjectClass);
        if (!entity.hasSingleIdAttribute()) {
            return ids.stream().distinct().map(this::findById).flatMap(Optional::stream).toList();
        }
        String idProperty = entity.getId(entity.getIdType().getJavaType()).getName();
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<P> query = cb.createQuery(persistenceObjectClass);
        Root<P> root = query.from(persistenceObjectClass);
        query.select(root).where(root.get(idProperty).in(ids));
        return convert(entityManager.createQuery(query).getResultList());
    }

    /**
     * 批量保存传入的对象。
     *
     * <p>JPA 实现调用 <code>aggregates.isEmpty()</code>。</p>
     *
     * @param aggregates 待处理聚合根集合
     * @return 根据执行路径返回<code>Collections.emptyList()</code>、<code>result</code>
     */
    @Override
    public List<M> saveBatch(Collection<M> aggregates) {
        if (Objects.isNull(aggregates) || aggregates.isEmpty()) {
            return List.of();
        }
        List<M> result = List.copyOf(aggregates).stream().map(this::save).toList();
        entityManager.flush();
        return result;
    }

    /**
     * 按主键更新可见聚合，未命中的记录计零。
     *
     * @param aggregates 待处理的聚合集合
     * @return 实际更新的行数
     */
    @Override
    public int updateBatchById(Collection<M> aggregates) {
        if (Objects.isNull(aggregates) || aggregates.isEmpty()) {
            return 0;
        }
        int count = (int) List.copyOf(aggregates).stream().map(this::updateById).filter(Objects::nonNull).count();
        entityManager.flush();
        return count;
    }

    /**
     * 逐个应用实体主键策略，全部写入参与同一事务。
     *
     * @param aggregates 待处理的聚合集合
     * @return 实际处理的聚合数量
     */
    @Override
    public int insertOrUpdateBatch(Collection<M> aggregates) {
        if (Objects.isNull(aggregates) || aggregates.isEmpty()) {
            return 0;
        }
        List<M> batch = List.copyOf(aggregates);
        batch.forEach(this::insertOrUpdate);
        entityManager.flush();
        return batch.size();
    }

    /**
     * 通过实体删除逐一处理可见主键，保留实体回调和逻辑删除策略。
     *
     * @param ids 待处理的主键集合
     * @return 实际删除的记录数
     */
    @Override
    public int deleteByIds(Collection<ID> ids) {
        if (Objects.isNull(ids) || ids.isEmpty()) {
            return 0;
        }
        return (int) ids.stream().filter(Objects::nonNull).distinct().filter(this::removeById).count();
    }

    private String entityName() {
        return entityManager.getMetamodel().entity(persistenceObjectClass).getName();
    }

    /**
     * 读取满足条件的第一条记录。
     *
     * <p>JPA 实现调用 <code>entityManager.createQuery("SELECT p FROM " + entityName() + " p", persistenceObjectClass)</code>。</p>
     *
     * @return 第一个匹配条件的结果
     */
    @Override
    public Optional<M> findFirst() {
        List<P> results = entityManager
                .createQuery("SELECT p FROM " + entityName() + " p", persistenceObjectClass)
                .setMaxResults(1)
                .getResultList();
        return results.isEmpty() ? Optional.empty() : Optional.ofNullable(results.get(0)).map(this::toModel);
    }

    /**
     * 查询存储中符合条件的记录。
     *
     * <p>JPA 实现调用 <code>entityManager.createQuery("SELECT p FROM " + entityName() + " p", persistenceObjectClass)</code>。</p>
     *
     * @return 满足条件的结果列表
     */
    @Override
    public List<M> findAll() {
        return convert(entityManager
                .createQuery("SELECT p FROM " + entityName() + " p", persistenceObjectClass)
                .getResultList());
    }

    /**
     * 统计符合查询范围的数据数量。
     *
     * <p>JPA 实现调用 <code>entityManager.createQuery("SELECT COUNT(p) FROM " + entityName() + " p", Long.class)</code>。</p>
     *
     * @return 满足筛选条件的记录数量
     */
    @Override
    public long count() {
        Long result = entityManager
                .createQuery("SELECT COUNT(p) FROM " + entityName() + " p", Long.class)
                .getSingleResult();
        return Objects.nonNull(result) ? result : 0L;
    }

    /**
     * 根据分页参数和查询条件读取结果。
     *
     * <p>JPA 实现调用 <code>entityManager.getCriteriaBuilder()</code>。</p>
     *
     * @param query 查询条件
     * @return 实际返回<code>Page.succeed(records, count(query), current, query.getSize())</code>
     */
    @Override
    public Page<M> page(Query<M> query) {
        long current = Math.max(1L, query.getCurrent());
        long size = query.getSize();
        List<M> records = read(query, size < 0 ? 0 : Math.multiplyExact(current - 1, size), size, size >= 0);
        return Page.succeed(records, count(query), current, size);
    }

    /**
     * 统计符合查询范围的数据数量。
     *
     * <p>JPA 实现调用 <code>entityManager.getCriteriaBuilder()</code>。</p>
     *
     * @param query 查询条件
     * @return 满足筛选条件的记录数量
     */
    @Override
    public long count(Query<M> query) {
        query.requireEntityQuery();
        return JpaCriteriaQueries.count(entityManager, persistenceObjectClass, (cb, root) -> buildPredicates(cb, root, query));
    }

    /**
     * 读取满足条件的第一条记录。
     *
     * <p>JPA 实现调用 <code>entityManager.getCriteriaBuilder()</code>。</p>
     *
     * @param query 查询条件
     * @return 第一个匹配条件的结果
     */
    @Override
    public Optional<M> findFirst(Query<M> query) {
        return read(query, 0, 1, false).stream().findFirst();
    }

    /**
     * 按查询条件读取记录列表。
     *
     * <p>JPA 实现调用 <code>entityManager.getCriteriaBuilder()</code>。</p>
     *
     * @param query 查询条件
     * @return 满足条件的结果列表
     */
    @Override
    public List<M> findList(Query<M> query) {
        return read(query, 0, -1, false);
    }

    /**
     * 按游标查询指定数量的对象。沿用普通条件和排序，无需额外统计总数。
     * @param query 包含游标边界及排序的查询
     * @param limit 最大返回条数
     * @return 满足条件的领域对象
     */
    public List<M> findList(Query<M> query, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return read(query, 0, limit, false);
    }

    private List<M> read(Query<M> query, long offset, long limit, boolean paged) {
        List<P> rows = JpaCriteriaQueries.rows(entityManager, persistenceObjectClass, query, this::persistenceProperty,
                (cb, root) -> buildPredicates(cb, root, query), offset, limit, paged);
        List<M> models = convert(rows);
        if (!models.isEmpty() && query.shouldFill()) {
            fill(query, models);
        }
        return models;
    }

    /**
     * 按条件查询 Map 列表（对应 {@code selectMaps(Wrapper)}）。
     *
     * <p>JPA 实现调用 <code>entityManager.getCriteriaBuilder()</code>。</p>
     *
     * @param query 查询条件
     * @return 查询结果
     */
    @Override
    public List<Map<String, Object>> maps(Query<M> query) {
        if (query.hasProjections()) {
            return JpaCriteriaQueries.project(entityManager, persistenceObjectClass, query, this::persistenceProperty,
                    this::persistenceProperty, (cb, root) -> buildPredicates(cb, root, query));
        }
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> cq = cb.createTupleQuery();
        Root<P> root = cq.from(persistenceObjectClass);
        selectMapColumns(cq, root);
        applyWhere(cq, buildPredicates(cb, root, query));
        JpaCriteriaQueries.order(cq, cb, root, query, this::persistenceProperty);
        TypedQuery<Tuple> typedQuery = entityManager.createQuery(cq);
        long current = Math.max(1L, query.getCurrent());
        if (query.getSize() >= 0L) {
            int size = Math.toIntExact(query.getSize());
            typedQuery.setFirstResult(Math.toIntExact((current - 1L) * query.getSize()));
            typedQuery.setMaxResults(size);
        }
        return typedQuery.getResultList().stream()
                .map(tuple -> {
                    Map<String, Object> map = new java.util.LinkedHashMap<>();
                    for (jakarta.persistence.TupleElement<?> element : tuple.getElements()) {
                        String alias = element.getAlias();
                        Object value = tuple.get(element);
                        if ("id".equals(alias) && persistenceObjectClass.isInstance(value)) {
                            // IdClass 的复合主键由 JPA 按实体元模型还原。
                            value = entityManager.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(value);
                        }
                        map.put(alias, value);
                    }
                    return map;
                })
                .collect(Collectors.toList());
    }

    /**
     * 投影业务键与租户，使用稳定的结果别名。
     * @param criteria Tuple 查询
     * @param root 持久化实体根
     */
    protected void selectMapColumns(CriteriaQuery<Tuple> criteria, Root<P> root) {
        criteria.multiselect(root.get("id").alias("id"), root.get("tenantId").alias("tenantId"));
    }

    /**
     * 删除匹配查询条件的记录。
     *
     * <p>JPA 实现调用 <code>entityManager.getCriteriaBuilder()</code>。</p>
     *
     * @param query 查询条件
     * @return 实际返回<code>entityManager.createQuery(criteriaDelete).executeUpdate() &gt; 0</code>
     */
    @Override
    public boolean deleteByQuery(Query<M> query) {
        query.requireEntityQuery();
        CriteriaBuilder criteriaBuilder = entityManager.getCriteriaBuilder();
        CriteriaDelete<P> criteriaDelete = criteriaBuilder.createCriteriaDelete(persistenceObjectClass);
        Root<P> root = criteriaDelete.from(persistenceObjectClass);
        List<Predicate> predicates = buildPredicates(criteriaBuilder, root, query);
        if (predicates.isEmpty()) {
            throw new IllegalArgumentException("Refusing to delete without query predicates");
        }
        criteriaDelete.where(predicates.toArray(Predicate[]::new));
        return entityManager.createQuery(criteriaDelete).executeUpdate() > 0;
    }

    /**
     * 接收<code>fill</code>回调，当前实现无需在此步骤更新状态。
     *
     * @param query 查询条件
     * @param model 待填充聚合根
     */
    @Override
    public void fill(Query<M> query, AggregateRoot<?> model) {
        // 业务仓储按需覆盖
    }

    /**
     * 将领域属性名映射为 JPA 持久化属性名。
     *
     * <p>默认同名；当 Domain 与 PO 命名不同时由具体仓储覆盖。本方法返回
     * JPA property，而不是数据库 column。
     *
     * @param domainProperty 领域属性名
     * @return 对应的持久化属性名
     */
    protected String persistenceProperty(String domainProperty) {
        return JpaCriteriaQueries.property(entityManager, modelClass, persistenceObjectClass, domainProperty);
    }

    /**
     * 根据 Query 属性空间选择领域映射或 PO 直接属性，并校验类型边界。
     *
     * @param condition 查询条件
     * @return 对应的持久化属性名
     */
    protected String persistenceProperty(LambdaCondition condition) {
        Objects.requireNonNull(condition, "condition must not be null");
        condition.propertyRef().requireCompatible(modelClass, persistenceObjectClass);
        if (condition.propertyRef().isPersistence()) {
            return condition.property();
        }
        return persistenceProperty(condition.property());
    }

    /**
     * 构造租户、系统和查询条件对应的 JPA 谓词。
     *
     * @param criteriaBuilder JPA 条件构造器
     * @param root            持久化对象查询根
     * @param query           领域查询
     * @return JPA 谓词列表
     */
    protected List<Predicate> buildPredicates(CriteriaBuilder criteriaBuilder, Root<P> root, Query<M> query) {
        List<Predicate> predicates = new ArrayList<>();
        if (!query.isIgnoreTenantId()) {
            addContextPredicate(criteriaBuilder, root, predicates, "tenantId",
                    ThreadContext.get(ContextConstants.TENANT_ID));
        }
        addContextPredicate(criteriaBuilder, root, predicates, "systemId",
                ThreadContext.get(ContextConstants.SYSTEM_ID));

        JpaCriteriaQueries.filter(criteriaBuilder, root, predicates, query, this::persistenceProperty);
        return predicates;
    }

    /**
     * 有上下文值且目标属性可访问时加入等值条件。
     *
     * @param criteriaBuilder 创建 JPA 查询、谓词和排序的构建器
     * @param root            当前查询指向的 JPA 实体根
     * @param predicates      累积当前查询条件的谓词列表
     * @param property        用于定位 SQL 列的 Java 属性名
     * @param value           当前条件操作数或待写入字段值
     */
    private void addContextPredicate(CriteriaBuilder criteriaBuilder, Root<P> root,
                                     List<Predicate> predicates, String property, String value) {
        if (Objects.isNull(value)) {
            return;
        }
        try {
            predicates.add(criteriaBuilder.equal(root.get(property), value));
        } catch (IllegalArgumentException exception) {
            log.debug("Persistence type {} has no {} property", persistenceObjectClass.getName(), property);
        }
    }

    /**
     * 在存在有效谓词时设置 JPA 查询的筛选条件。
     *
     * @param criteriaQuery 待装配的 JPA 查询
     * @param predicates    累积当前查询条件的谓词列表
     */
    private void applyWhere(CriteriaQuery<?> criteriaQuery, List<Predicate> predicates) {
        if (!predicates.isEmpty()) {
            criteriaQuery.where(predicates.toArray(Predicate[]::new));
        }
    }

    /**
     * 将持久化对象转换为领域模型。
     *
     * <p>JPA 实现调用 <code>BeanKit.copy(persistenceObject, modelClass)</code>。</p>
     *
     * @param persistenceObject persistence object
     * @return 由持久化数据构造的领域模型
     */
    @Override
    public M toModel(P persistenceObject) {
        if (Objects.isNull(persistenceObject)) {
            return null;
        }
        return BeanKit.copy(persistenceObject, modelClass);
    }

    /**
     * 将领域模型转换为仓储使用的持久化对象。
     *
     * <p>JPA 实现调用 <code>BeanKit.copy(model, persistenceObjectClass)</code>。</p>
     *
     * @param model domain model
     * @return 由领域模型生成的持久化对象
     */
    @Override
    public P toPersistenceObject(M model) {
        if (Objects.isNull(model)) {
            return null;
        }
        return BeanKit.copy(model, persistenceObjectClass);
    }

    /**
     * 将查询返回的持久化对象依序转换为领域模型。
     *
     * @param persistenceObjects 数据库返回的持久化对象列表
     * @return 领域模型列表
     */
    private List<M> convert(List<P> persistenceObjects) {
        return persistenceObjects.stream().map(this::toModel).collect(Collectors.toList());
    }
}
