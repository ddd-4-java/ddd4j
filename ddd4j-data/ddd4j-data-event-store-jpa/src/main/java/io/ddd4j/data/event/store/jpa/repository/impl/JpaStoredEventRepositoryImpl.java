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
package io.ddd4j.data.event.store.jpa.repository.impl;

import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntity;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntityId;
import io.ddd4j.data.event.store.jpa.model.StoredEventRecord;
import io.ddd4j.data.event.store.jpa.query.StoredEventQuery;
import io.ddd4j.data.event.store.jpa.repository.JpaStoredEventRepository;
import io.ddd4j.data.jpa.repository.impl.BaseRepositoryImpl;
import io.ddd4j.data.jpa.repository.internal.JpaCriteriaQueries;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.LockModeType;
import jakarta.persistence.NoResultException;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 基于 {@link EntityManager} 的 {@link JpaStoredEventRepository} 实现。
 *
 * <p>纯 JPA 实现，不依赖 Spring Data 或任何特定 JPA 提供者。
 * 复用父类的行插入、条件查询和计数。每次访问重新取得租户并拒绝历史改写。
 * 只有跨租户的全局位置锁和位置分配使用专属 JPQL。
 *
 * <p>每个非空批次先由 {@link #lockLatestPosition()} 锁住已有的末行，
 * 再由 {@link #nextPosition()} 读取包含本事务写入的全局最大位置并加一。
 * 空表无行可锁。并发分配冲突由 {@code uk_event_store_position} 阻止，
 * 调用方须回滚整个事务，重试时重新校验流版本。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
public class JpaStoredEventRepositoryImpl
        extends BaseRepositoryImpl<StoredEventRecord, StoredEventEntity, StoredEventQuery, StoredEventEntityId>
        implements JpaStoredEventRepository {

    /**
     * 构造仓储实例。
     *
     * @param entityManager JPA 实体管理器（由调用方管理生命周期）
     * @throws NullPointerException entityManager 为 null 时抛出
     */
    public JpaStoredEventRepositoryImpl(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
        // 默认构造链使用 SCOPED，仅登记映射，不向全局注册当前事务的 EntityManager。
        registerToRegistry();
    }

    /**
     * 为违反只追加约束的仓储操作创建异常。
     *
     * @return 告知调用方不能修改已有事件的异常
     */
    private static UnsupportedOperationException appendOnly() {
        return new UnsupportedOperationException("Use EventStore.append to write event history");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void lockLatestPosition() {
        entityManager.createQuery("select e.position from StoredEventEntity e order by e.position desc", Long.class)
                .setMaxResults(1)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long nextPosition() {
        try {
            Long maxPosition = entityManager.createQuery(
                            "SELECT COALESCE(MAX(e.position), 0) FROM StoredEventEntity e",
                            Long.class)
                    // 位置查询必须看到本事务之前保存的事件，不改变 EntityManager 的 flush 模式。
                    .setFlushMode(FlushModeType.AUTO)
                    .getSingleResult();
            return (Objects.nonNull(maxPosition) ? maxPosition : 0L) + 1L;
        } catch (NoResultException e) {
            return 1L;
        }
    }

    /**
     * 先限定当前事件租户，再叠加调用方的流和位置条件。
     *
     * @param cb    用于构造谓词的 Criteria 构建器
     * @param root  当前事件表的查询根节点
     * @param query 当前操作的查询条件
     * @return 带租户边界的事件筛选谓词
     */
    @Override
    protected final List<Predicate> buildPredicates(CriteriaBuilder cb, Root<StoredEventEntity> root,
                                                    Query<StoredEventRecord> query) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("tenantId"), EventStoreTenant.current()));
        JpaCriteriaQueries.filter(cb, root, predicates, query, this::persistenceProperty);
        return predicates;
    }

    /**
     * 仅在复合主键属于当前租户时按键读取事件行。
     *
     * @param id 包含事件行标识和租户的复合主键
     * @return 当前租户的事件行，缺失或跨租户时为空
     */
    @Override
    public final Optional<StoredEventEntity> findDataById(StoredEventEntityId id) {
        if (Objects.isNull(id) || !EventStoreTenant.current().equals(id.getTenantId())) {
            return Optional.empty();
        }
        return super.findDataById(id);
    }

    /**
     * 使用默认事件查询读取当前租户的首条记录。
     *
     * @return 首条可见事件，没有记录时为空
     */
    @Override
    public final Optional<StoredEventRecord> findFirst() {
        return findFirst(new StoredEventQuery());
    }

    /**
     * 使用默认事件查询读取当前租户的全部历史。
     *
     * @return 当前租户可见的事件列表
     */
    @Override
    public final List<StoredEventRecord> findAll() {
        return findList(new StoredEventQuery());
    }

    /**
     * 使用与事件读取一致的租户范围统计历史行。
     *
     * @return 当前租户的事件行数
     */
    @Override
    public final long count() {
        return count(new StoredEventQuery());
    }

    /**
     * 新增只能写入当前租户，物理标识和审计由基础实体在持久化时生成。
     *
     * @param row 所属租户必须与当前上下文一致的事件实体
     * @return 本次追加的事件实体
     * @throws IllegalArgumentException 事件行租户与当前租户不一致时
     */
    @Override
    public StoredEventEntity insertData(StoredEventEntity row) {
        if (!EventStoreTenant.current().equals(Objects.requireNonNull(row, "row").getTenantId())) {
            throw new IllegalArgumentException("Event tenant does not match the current tenant");
        }
        return super.insertData(row);
    }

    // 批量和按主键的操作最终进入单条写入路径。历史不可覆盖，也不能通过条件更新绕过实体回调。

    /**
     * 禁止使用通用保存入口写入事件，新事件须通过 {@code EventStore.append} 追加。
     *
     * @param record 请求写入的事件记录
     * @return 此操作始终抛出异常，不返回结果
     * @throws UnsupportedOperationException 事件历史只允许追加
     */
    @Override
    public final StoredEventRecord save(StoredEventRecord record) {
        throw appendOnly();
    }

    /**
     * 禁止通过主键覆盖历史事件，新事件须通过 {@code EventStore.append} 追加。
     *
     * @param record 请求写入的事件记录
     * @return 此操作始终抛出异常，不返回结果
     * @throws UnsupportedOperationException 事件历史只允许追加
     */
    @Override
    public final StoredEventRecord insertOrUpdate(StoredEventRecord record) {
        throw appendOnly();
    }

    /**
     * 禁止按主键更新历史事件，新事件须通过 {@code EventStore.append} 追加。
     *
     * @param record 请求写入的事件记录
     * @return 此操作始终抛出异常，不返回结果
     * @throws UnsupportedOperationException 事件历史只允许追加
     */
    @Override
    public final StoredEventRecord updateById(StoredEventRecord record) {
        throw appendOnly();
    }

    /**
     * 禁止以数据对象替换事件行，新事件须通过 {@code EventStore.append} 追加。
     *
     * @param id  请求指定的事件行复合主键
     * @param row 请求写入的事件行
     * @return 此操作始终抛出异常，不返回结果
     * @throws UnsupportedOperationException 事件历史只允许追加
     */
    @Override
    public final Optional<StoredEventEntity> updateDataById(StoredEventEntityId id, StoredEventEntity row) {
        throw appendOnly();
    }

    /**
     * 禁止按主键删除历史事件，新事件须通过 {@code EventStore.append} 追加。
     *
     * @param id 请求指定的事件行复合主键
     * @return 此操作始终抛出异常，不返回结果
     * @throws UnsupportedOperationException 事件历史只允许追加
     */
    @Override
    public final int deleteDataById(StoredEventEntityId id) {
        throw appendOnly();
    }

    /**
     * 禁止按条件修改已有事件，新事件须通过 {@code EventStore.append} 追加。
     *
     * @param aggregate 请求提供的变更内容
     * @param query     请求指定的事件筛选条件
     * @return 此操作始终抛出异常，不返回结果
     * @throws UnsupportedOperationException 事件历史只允许追加
     */
    @Override
    public final boolean update(AggregateRoot<?> aggregate, Query<StoredEventRecord> query) {
        throw appendOnly();
    }

    /**
     * 禁止按条件删除事件历史，新事件须通过 {@code EventStore.append} 追加。
     *
     * @param query 请求指定的事件筛选条件
     * @return 此操作始终抛出异常，不返回结果
     * @throws UnsupportedOperationException 事件历史只允许追加
     */
    @Override
    public final boolean deleteByQuery(Query<StoredEventRecord> query) {
        throw appendOnly();
    }
}
