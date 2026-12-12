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
package io.ddd4j.data.jpa.repository.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.convert.Convert;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.relational.internal.JpaConditionalUpdate;
import io.ddd4j.data.relational.internal.JpaCriteriaQueries;
import io.ddd4j.kit.lang.ReflectKit;
import io.ddd4j.kit.lang.StrKit;
import jakarta.persistence.Column;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TransactionRequiredException;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Selection;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.SingularAttribute;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 普通业务仓储的 JPA 继承入口，复用聚合仓储的对象映射、查询和批量操作。
 * 数据对象使用 JPA 实体映射，事务由传入实体管理器的调用方管理。
 *
 * @param <M> 领域聚合类型
 * @param <P> JPA 实体类型
 * @param <ID> JPA 主键类型，可以使用复合主键
 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<M extends AggregateRoot<?>, P, ID extends Serializable>
        extends JpaAggregateRepository<M, P, ID> {

    private static final Set<String> MANAGED_PROPERTIES =
            Set.of("tenantId", "createdBy", "createdTime", "updatedTime", "deleted");

    /** 宿主显式绑定的租户；传统构造入口由实体映射管理范围。 */
    private String tenantId;
    /** JPA 元模型中保存当前行租户的属性。 */
    private SingularAttribute<? super P, ?> tenantAttribute;
    /** JPA 元模型中保存逻辑删除标记的属性。 */
    private SingularAttribute<? super P, ?> deletionAttribute;

    /** 由事务宿主通过 bind 创建普通业务仓储。 */
    protected BaseRepositoryImpl() {
    }

    /**
     * 绑定事务宿主提供的实体管理器及租户。模型和实体由业务子类的泛型声明确定。
     * @param <R> 具体仓储类型
     * @param repositoryType 具有无参构造器的业务仓储
     * @param manager 当前事务的实体管理器
     * @param tenantId 当前租户
     * @return 当前作用域内的独立仓储实例
     */
    public static <R extends BaseRepositoryImpl<?, ?, ?>> R bind(Class<R> repositoryType, EntityManager manager,
                                                                 String tenantId) {
        R repository = ReflectKit.newInstance(repositoryType);
        BaseRepositoryImpl<?, ?, ?> base = repository;
        base.bindTenant(manager, tenantId);
        return repository;
    }

    private void bindTenant(EntityManager manager, String tenant) {
        if (StrKit.isBlank(tenant)) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        entityManager = Objects.requireNonNull(manager, "manager");
        tenantId = tenant;
        var entity = manager.getMetamodel().entity(persistenceClass);
        var attributes = entity.getSingularAttributes();
        tenantAttribute = scopeAttribute(attributes, "tenantId", "tenant_id");
        deletionAttribute = scopeAttribute(attributes, "deleted", "deleted");
    }

    private SingularAttribute<? super P, ?> scopeAttribute(Set<SingularAttribute<? super P, ?>> attributes,
                                                             String name, String column) {
        return attributes.stream().filter(attr -> name.equals(attr.getName())
                        || column.equalsIgnoreCase(JpaCriteriaQueries.columnName(attr)))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Missing scope property "
                        + name + " on " + persistenceClass.getName()));
    }

    /**
     * @param <T> 操作结果类型
     * @param action 使用模型或查询对象快捷方法的同步操作
     * @return 操作结果
     */
    public <T> T withRepository(Supplier<T> action) {
        return RepositoryRegistry.withRepository(modelClass, this, action);
    }

    /**
     * @param entityManager 宿主提供的实体管理器
     * @param modelClass 聚合类型
     * @param persistenceClass JPA 实体类型
     */
    protected BaseRepositoryImpl(EntityManager entityManager, Class<M> modelClass, Class<P> persistenceClass) {
        super(entityManager, modelClass, persistenceClass);
    }

    /** {@inheritDoc} */
    @Override
    public Optional<M> findById(ID id) {
        return findDataById(id).map(this::toModel);
    }

    /** {@inheritDoc} */
    @Override
    public M save(M aggregate) {
        return Objects.isNull(tenantId) ? super.save(aggregate) :
                toModel(insertData(toPersistenceObject(Objects.requireNonNull(aggregate, "aggregate"))));
    }

    /** {@inheritDoc} */
    @Override
    public Optional<M> findFirst() {
        return Objects.isNull(tenantId) ? super.findFirst() : findFirst(new Query<M>() { });
    }

    /** {@inheritDoc} */
    @Override
    public long count() {
        return Objects.isNull(tenantId) ? super.count() : count(new Query<M>() { });
    }

    /** {@inheritDoc} */
    @Override
    public List<M> findAll() {
        return Objects.isNull(tenantId) ? super.findAll() : findList(new Query<M>() { });
    }

    /** {@inheritDoc} */
    @Override
    public List<M> findByIds(Collection<ID> ids) {
        if (Objects.isNull(tenantId) || Objects.isNull(ids) || ids.isEmpty()) {
            return super.findByIds(ids);
        }
        var entity = entityManager.getMetamodel().entity(persistenceClass);
        if (!entity.hasSingleIdAttribute()) {
            return ids.stream().distinct().map(this::findById).flatMap(Optional::stream).toList();
        }
        var cb = entityManager.getCriteriaBuilder();
        var select = cb.createQuery(persistenceClass);
        var root = select.from(persistenceClass);
        String key = entity.getId(entity.getIdType().getJavaType()).getName();
        select.where(visibility(cb, root), root.get(key).in(ids));
        return entityManager.createQuery(select).getResultList().stream().map(this::toModel).toList();
    }

    /** {@inheritDoc} */
    @Override
    protected List<Predicate> buildPredicates(CriteriaBuilder cb, Root<P> root, Query<M> query) {
        List<Predicate> conditions = super.buildPredicates(cb, root, query);
        if (Objects.nonNull(tenantId)) {
            conditions.add(visibility(cb, root));
        }
        return conditions;
    }

    /** {@inheritDoc} */
    @Override
    protected void selectMapColumns(CriteriaQuery<Tuple> criteria, Root<P> root) {
        if (Objects.isNull(tenantId)) {
            super.selectMapColumns(criteria, root);
            return;
        }
        var entity = root.getModel();
        Selection<?> id = entity.hasSingleIdAttribute()
                ? root.get(entity.getId(entity.getIdType().getJavaType()).getName()) : root;
        criteria.multiselect(id.alias("id"), root.get(tenantAttribute.getName()).alias("tenantId"));
    }

    private Predicate visibility(CriteriaBuilder cb, Root<P> root) {
        return cb.and(cb.equal(root.get(tenantAttribute.getName()), tenantId),
                cb.equal(root.get(deletionAttribute.getName()), Convert.convert(deletionAttribute.getJavaType(), 0)));
    }

    /** {@inheritDoc} */
    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<M> query) {
        query.requireEntityQuery();
        if (Objects.isNull(tenantId)) {
            return super.update(aggregate, query);
        }
        return JpaConditionalUpdate.apply(entityManager, persistenceClass, modelClass.cast(aggregate), query,
                (cb, root) -> buildPredicates(cb, root, query));
    }

    /** {@inheritDoc} */
    @Override
    public boolean deleteByQuery(Query<M> query) {
        if (Objects.isNull(tenantId)) {
            return super.deleteByQuery(query);
        }
        query.requireEntityQuery();
        requireTransaction();
        if (!query.hasConditions()) {
            throw new IllegalArgumentException("Refusing to delete without query predicates");
        }
        var cb = entityManager.getCriteriaBuilder();
        var select = cb.createQuery(persistenceClass);
        var root = select.from(persistenceClass);
        select.where(buildPredicates(cb, root, query).toArray(Predicate[]::new));
        var rows = entityManager.createQuery(select).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        rows.forEach(row -> setAttribute(row, deletionAttribute, Convert.convert(deletionAttribute.getJavaType(), 1)));
        return !rows.isEmpty();
    }

    @Override
    @SuppressWarnings("unchecked")
    public M updateById(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        return updateDataById((ID) aggregate.id(), toPersistenceObject(aggregate)).map(this::toModel).orElse(null);
    }

    @Override
    public boolean removeById(ID id) {
        return deleteDataById(id) > 0;
    }

    /**
     * @param id JPA 实体主键
     * @return 实体管理器中的数据对象，未命中返回空
     */
    public Optional<P> findDataById(ID id) {
        return lookup(id, false);
    }

    private Optional<P> lookup(ID id, boolean forWrite) {
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        if (Objects.isNull(tenantId)) {
            return Optional.ofNullable(entityManager.find(persistenceClass, id));
        }
        var cb = entityManager.getCriteriaBuilder();
        var criteria = cb.createQuery(persistenceClass);
        Root<P> root = criteria.from(persistenceClass);
        var conditions = new ArrayList<Predicate>();
        conditions.add(visibility(cb, root));
        var entity = entityManager.getMetamodel().entity(persistenceClass);
        if (entity.hasSingleIdAttribute()) {
            conditions.add(cb.equal(root.get(entity.getId(entity.getIdType().getJavaType()).getName()), id));
        } else {
            entity.getIdClassAttributes().forEach(attr ->
                    conditions.add(cb.equal(root.get(attr.getName()), BeanUtil.getProperty(id, attr.getName()))));
        }
        criteria.where(conditions.toArray(Predicate[]::new));
        var typed = entityManager.createQuery(criteria).setMaxResults(1);
        if (forWrite) {
            typed.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        }
        return typed.getResultList().stream().findFirst();
    }

    /**
     * @param row 待持久化的新实体
     * @return 进入持久化上下文的实体，生成主键的时点由 JPA 映射决定
     */
    public P insertData(P row) {
        requireTransaction();
        Objects.requireNonNull(row, "row");
        if (Objects.nonNull(tenantId)) {
            if (entityManager.contains(row)) {
                throw new IllegalArgumentException("insertData requires a new entity");
            }
            setAttribute(row, tenantAttribute, tenantId);
            setAttribute(row, deletionAttribute, Convert.convert(deletionAttribute.getJavaType(), 0));
        }
        entityManager.persist(row);
        return row;
    }

    /**
     * 把数据对象的可写业务字段写入指定主键的受管实体。
     *
     * @param id JPA 实体主键
     * @param row 提供可写业务字段的数据对象
     * @return 更新后的受管实体，未命中返回空
     */
    public Optional<P> updateDataById(ID id, P row) {
        requireTransaction();
        Objects.requireNonNull(row, "row");
        return (Objects.isNull(tenantId) ? findDataById(id) : lookup(id, true)).map(managed -> {
            applyDataUpdate(row, managed);
            return managed;
        });
    }

    /**
     * 默认更新单表的可写基本属性。业务仓储可以补充自己的嵌入对象或关系映射。
     *
     * @param row 提供新值的数据对象
     * @param managed 当前事务中的受管实体
     */
    protected void applyDataUpdate(P row, P managed) {
        for (SingularAttribute<? super P, ?> attribute :
                entityManager.getMetamodel().entity(persistenceClass).getSingularAttributes()) {
            if (attribute.equals(tenantAttribute) || attribute.equals(deletionAttribute) || !isWritable(attribute)) {
                continue;
            }
            if (attribute.getJavaMember() instanceof Field field) {
                ReflectKit.setFieldValue(managed, field, ReflectKit.getFieldValue(row, field));
            } else {
                var property = BeanUtil.getBeanDesc(persistenceClass).getProp(attribute.getName());
                property.setValue(managed, property.getValue(row));
            }
        }
    }

    /**
     * 按实体的 JPA 删除映射移除记录。
     *
     * @param id JPA 实体主键
     * @return 删除命中的记录数
     */
    public int deleteDataById(ID id) {
        requireTransaction();
        Optional<P> row = Objects.isNull(tenantId) ? findDataById(id) : lookup(id, true);
        if (Objects.isNull(tenantId)) {
            row.ifPresent(entityManager::remove);
        } else {
            row.ifPresent(record -> setAttribute(record, deletionAttribute, Convert.convert(deletionAttribute.getJavaType(), 1)));
        }
        return row.isPresent() ? 1 : 0;
    }

    private void setAttribute(P row, SingularAttribute<? super P, ?> attribute, Object value) {
        if (attribute.getJavaMember() instanceof Field field) {
            ReflectKit.setFieldValue(row, field, value);
        } else {
            BeanUtil.setProperty(row, attribute.getName(), value);
        }
    }

    private static boolean isWritable(SingularAttribute<?, ?> attribute) {
        if (attribute.isId() || attribute.isVersion() || MANAGED_PROPERTIES.contains(attribute.getName())
                || attribute.getPersistentAttributeType() != Attribute.PersistentAttributeType.BASIC) {
            return false;
        }
        Column column = ((AnnotatedElement) attribute.getJavaMember()).getAnnotation(Column.class);
        return Objects.isNull(column) || column.updatable();
    }

    private void requireTransaction() {
        if (!entityManager.isJoinedToTransaction()) {
            throw new TransactionRequiredException("A caller-managed JPA transaction is required");
        }
    }
}
