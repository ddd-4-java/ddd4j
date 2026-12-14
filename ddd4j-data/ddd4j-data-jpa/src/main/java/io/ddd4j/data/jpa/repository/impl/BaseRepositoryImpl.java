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

import lombok.val;
import java.util.Collections;
import java.util.stream.Collectors;
import com.google.common.collect.ImmutableSet;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.convert.Convert;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.jpa.repository.internal.JpaConditionalUpdate;
import io.ddd4j.data.jpa.repository.internal.JpaCriteriaQueries;
import io.ddd4j.kit.lang.ReflectKit;
import io.ddd4j.kit.lang.StrKit;
import javax.persistence.*;
import javax.persistence.criteria.*;
import javax.persistence.metamodel.Attribute;
import javax.persistence.metamodel.SingularAttribute;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.util.*;

/**
 * 普通业务仓储的 JPA 继承入口，复用聚合仓储的对象映射、查询和批量操作。
 * 数据对象使用 JPA 实体映射，事务由传入实体管理器的调用方管理。
 *
 * @param <M>  领域聚合类型
 * @param <P>  JPA 实体类型
 * @param <Q>  默认查询类型
 * @param <ID> JPA 主键类型，可以使用复合主键
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<M extends AggregateRoot<?>, P, Q extends Query<M>, ID extends Serializable>
        extends AbstractJpaAggregateRepository<M, P, Q, ID> {

    /**
     * 由仓储维护、禁止业务对象覆盖的属性名。
     */
    private static final Set<String> MANAGED_PROPERTIES =
            ImmutableSet.of("tenantId", "createdBy", "createdTime", "updatedTime", "deleted");

    /**
     * 宿主显式绑定的租户；传统构造入口由实体映射管理范围。
     */
    private String tenantId;
    /**
     * JPA 元模型中保存当前行租户的属性。
     */
    private SingularAttribute<? super P, ?> tenantAttribute;
    /**
     * JPA 元模型中保存逻辑删除标记的属性。
     */
    private SingularAttribute<? super P, ?> deletionAttribute;

    /**
     * 由事务宿主通过 bind 创建普通业务仓储。
     */
    protected BaseRepositoryImpl() {
    }

    /**
     * 绑定聚合仓储读写业务行所需的持久化组件。
     *
     * @param entityManager          宿主提供的实体管理器
     * @param modelClass             聚合类型
     * @param persistenceObjectClass JPA 实体类型
     */
    protected BaseRepositoryImpl(EntityManager entityManager, Class<M> modelClass, Class<P> persistenceObjectClass) {
        super(entityManager, modelClass, persistenceObjectClass);
    }

    /**
     * 绑定事务宿主提供的实体管理器及租户。模型和实体由业务子类的泛型声明确定。
     *
     * @param <R>            具体仓储类型
     * @param repositoryType 具有无参构造器的业务仓储
     * @param manager        当前事务的实体管理器
     * @param tenantId       当前租户
     * @return 当前作用域内的独立仓储实例
     */
    public static <R extends BaseRepositoryImpl<?, ?, ?, ?>> R bind(Class<R> repositoryType, EntityManager manager,
                                                                    String tenantId) {
        R repository = ReflectKit.newInstance(repositoryType);
        BaseRepositoryImpl<?, ?, ?, ?> base = repository;
        base.bindTenant(manager, tenantId);
        base.registerToRegistry();
        return repository;
    }

    /**
     * 检查更新时能否由业务对象提供该属性。
     *
     * @param attribute 持久化元模型属性
     * @return 允许复制到受管实体时为 {@code true}
     */
    private static boolean isWritable(SingularAttribute<?, ?> attribute) {
        if (attribute.isId() || attribute.isVersion() || MANAGED_PROPERTIES.contains(attribute.getName())
                || attribute.getPersistentAttributeType() != Attribute.PersistentAttributeType.BASIC) {
            return false;
        }
        Column column = ((AnnotatedElement) attribute.getJavaMember()).getAnnotation(Column.class);
        return Objects.isNull(column) || column.updatable();
    }

    /**
     * 绑定当前租户和负责本次读写的实体管理器。
     *
     * @param manager 当前仓储使用的实体管理器
     * @param tenant  仓储限定的租户标识
     */
    private void bindTenant(EntityManager manager, String tenant) {
        if (StrKit.isBlank(tenant)) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        entityManager = Objects.requireNonNull(manager, "manager");
        tenantId = tenant;
        val entity = manager.getMetamodel().entity(persistenceObjectClass);
        val attributes = entity.getSingularAttributes();
        tenantAttribute = scopeAttribute(attributes, "tenantId", "tenant_id");
        deletionAttribute = scopeAttribute(attributes, "deleted", "deleted");
    }

    /**
     * 从元模型中查找限制行可见性的属性。
     *
     * @param attributes 实体元模型中的候选属性
     * @param name       待解析的名称
     * @param column     持久化列名
     * @return 与属性名或列名相符的单值属性
     */
    private SingularAttribute<? super P, ?> scopeAttribute(Set<SingularAttribute<? super P, ?>> attributes,
                                                           String name, String column) {
        return attributes.stream().filter(attr -> name.equals(attr.getName())
                        || column.equalsIgnoreCase(JpaCriteriaQueries.columnName(attr)))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Missing scope property "
                        + name + " on " + persistenceObjectClass.getName()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<M> findById(ID id) {
        return findDataById(id).map(this::toModel);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public M save(M aggregate) {
        return Objects.isNull(tenantId) ? super.save(aggregate) :
                toModel(insertData(toPersistenceObject(Objects.requireNonNull(aggregate, "aggregate"))));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<M> findFirst() {
        return Objects.isNull(tenantId) ? super.findFirst() : findFirst(new Query<M>() {
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long count() {
        return Objects.isNull(tenantId) ? super.count() : count(new Query<M>() {
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<M> findAll() {
        return Objects.isNull(tenantId) ? super.findAll() : findList(new Query<M>() {
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<M> findByIds(Collection<ID> ids) {
        if (Objects.isNull(tenantId) || Objects.isNull(ids) || ids.isEmpty()) {
            return super.findByIds(ids);
        }
        val entity = entityManager.getMetamodel().entity(persistenceObjectClass);
        if (!entity.hasSingleIdAttribute()) {
            return ids.stream().distinct().map(this::findById).filter(Optional::isPresent).map(Optional::get).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        }
        val cb = entityManager.getCriteriaBuilder();
        val select = cb.createQuery(persistenceObjectClass);
        val root = select.from(persistenceObjectClass);
        String key = entity.getId(entity.getIdType().getJavaType()).getName();
        select.where(visibility(cb, root), root.get(key).in(ids));
        return entityManager.createQuery(select).getResultList().stream().map(this::toModel).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected List<Predicate> buildPredicates(CriteriaBuilder cb, Root<P> root, Query<M> query) {
        List<Predicate> conditions = super.buildPredicates(cb, root, query);
        if (Objects.nonNull(tenantId)) {
            conditions.add(visibility(cb, root));
        }
        return conditions;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected void selectMapColumns(CriteriaQuery<Tuple> criteria, Root<P> root) {
        if (Objects.isNull(tenantId)) {
            super.selectMapColumns(criteria, root);
            return;
        }
        val entity = root.getModel();
        Selection<?> id = entity.hasSingleIdAttribute()
                ? root.get(entity.getId(entity.getIdType().getJavaType()).getName()) : root;
        criteria.multiselect(id.alias("id"), root.get(tenantAttribute.getName()).alias("tenantId"));
    }

    /**
     * 构造仓储的行可见性条件。
     *
     * @param cb   用于构造查询谓词的 Criteria 构建器
     * @param root 当前查询的实体根节点
     * @return 用于筛选当前作用域内记录的谓词
     */
    private Predicate visibility(CriteriaBuilder cb, Root<P> root) {
        return cb.and(cb.equal(root.get(tenantAttribute.getName()), tenantId),
                cb.equal(root.get(deletionAttribute.getName()), Convert.convert(deletionAttribute.getJavaType(), 0)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<M> query) {
        query.requireEntityQuery();
        if (Objects.isNull(tenantId)) {
            return super.update(aggregate, query);
        }
        return JpaConditionalUpdate.apply(entityManager, persistenceObjectClass, modelClass.cast(aggregate), query,
                (cb, root) -> buildPredicates(cb, root, query));
    }

    /**
     * {@inheritDoc}
     */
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
        val cb = entityManager.getCriteriaBuilder();
        val select = cb.createQuery(persistenceObjectClass);
        val root = select.from(persistenceObjectClass);
        select.where(buildPredicates(cb, root, query).toArray(new Predicate[0]));
        val rows = entityManager.createQuery(select).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        rows.forEach(row -> setAttribute(row, deletionAttribute, Convert.convert(deletionAttribute.getJavaType(), 1)));
        return !rows.isEmpty();
    }

    /**
     * 仅修改已存在且当前仓储可见的聚合。
     *
     * @param aggregate 参与本次写入的聚合
     * @return 按标识更新后的聚合，缺失时不新增
     */
    @Override
    @SuppressWarnings("unchecked")
    public M updateById(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        return updateDataById((ID) aggregate.id(), toPersistenceObject(aggregate)).map(this::toModel).orElse(null);
    }

    /**
     * 按标识删除当前仓储可见的记录。
     *
     * @param id 要定位的主键
     * @return 实际删除了记录时为 {@code true}
     */
    @Override
    public boolean removeById(ID id) {
        return deleteDataById(id) > 0;
    }

    /**
     * 按主键查找仓储可见的数据对象。
     *
     * @param id JPA 实体主键
     * @return 实体管理器中的数据对象，未命中返回空
     */
    public Optional<P> findDataById(ID id) {
        return lookup(id, false);
    }

    /**
     * 按主键查找当前作用域内的实体，并区分读取和写入场景。
     *
     * @param id       业务记录的主键
     * @param forWrite 是否为后续写入加载实体
     * @return 可操作的实体，未命中时为空
     */
    private Optional<P> lookup(ID id, boolean forWrite) {
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        if (Objects.isNull(tenantId)) {
            return Optional.ofNullable(entityManager.find(persistenceObjectClass, id));
        }
        val cb = entityManager.getCriteriaBuilder();
        val criteria = cb.createQuery(persistenceObjectClass);
        Root<P> root = criteria.from(persistenceObjectClass);
        val conditions = new ArrayList<Predicate>();
        conditions.add(visibility(cb, root));
        val entity = entityManager.getMetamodel().entity(persistenceObjectClass);
        if (entity.hasSingleIdAttribute()) {
            conditions.add(cb.equal(root.get(entity.getId(entity.getIdType().getJavaType()).getName()), id));
        } else {
            entity.getIdClassAttributes().forEach(attr ->
                    conditions.add(cb.equal(root.get(attr.getName()), BeanUtil.getProperty(id, attr.getName()))));
        }
        criteria.where(conditions.toArray(new Predicate[0]));
        val typed = entityManager.createQuery(criteria).setMaxResults(1);
        if (forWrite) {
            typed.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        }
        return typed.getResultList().stream().findFirst();
    }

    /**
     * 将新数据对象写入当前事务。
     *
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
     * @param id  JPA 实体主键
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
     * @param row     提供新值的数据对象
     * @param managed 当前事务中的受管实体
     */
    protected void applyDataUpdate(P row, P managed) {
        for (SingularAttribute<? super P, ?> attribute :
                entityManager.getMetamodel().entity(persistenceObjectClass).getSingularAttributes()) {
            if (attribute.equals(tenantAttribute) || attribute.equals(deletionAttribute) || !isWritable(attribute)) {
                continue;
            }
            if (attribute.getJavaMember() instanceof Field) {
                Field field = (Field) attribute.getJavaMember();
                ReflectKit.setFieldValue(managed, field, ReflectKit.getFieldValue(row, field));
            } else {
                val property = BeanUtil.getBeanDesc(persistenceObjectClass).getProp(attribute.getName());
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

    /**
     * 通过实体映射的成员写入属性值。
     *
     * @param row       待映射的数据行
     * @param attribute 持久化元模型属性
     * @param value     待处理的字段值
     */
    private void setAttribute(P row, SingularAttribute<? super P, ?> attribute, Object value) {
        if (attribute.getJavaMember() instanceof Field) {
            Field field = (Field) attribute.getJavaMember();
            ReflectKit.setFieldValue(row, field, value);
        } else {
            BeanUtil.setProperty(row, attribute.getName(), value);
        }
    }

    /**
     * 写入前确认当前持久化上下文已加入调用方事务。
     */
    private void requireTransaction() {
        if (!entityManager.isJoinedToTransaction()) {
            throw new TransactionRequiredException("A caller-managed JPA transaction is required");
        }
    }
}
