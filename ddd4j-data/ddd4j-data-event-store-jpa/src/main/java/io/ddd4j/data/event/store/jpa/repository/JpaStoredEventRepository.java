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
package io.ddd4j.data.event.store.jpa.repository;

import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntity;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntityId;
import io.ddd4j.data.event.store.jpa.model.StoredEventRecord;
import io.ddd4j.data.event.store.jpa.query.StoredEventQuery;
import io.ddd4j.data.jpa.repository.impl.BaseRepositoryImpl;
import io.ddd4j.data.jpa.repository.internal.JpaCriteriaQueries;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 事件历史使用基础仓储的行插入、按条件计数、查询和模型映射。
 * 仓储可随宿主跨请求复用，每次操作重新获取租户。通用查询不能解除租户隔离。
 * 全局位置不能按租户分段，只有下面两个分配操作需要看到全表。
 */
public abstract class JpaStoredEventRepository
        extends BaseRepositoryImpl<StoredEventRecord, StoredEventEntity, StoredEventQuery, StoredEventEntityId> {

    private static final long serialVersionUID = 1L;

    /** 版本校验通过后每批加锁一次。空表无行可锁，首次并发追加由唯一约束裁决。 */
    public abstract void lockLatestPosition();

    /** @return 包含当前事务先前追加记录的下一个全局位置 */
    public abstract long nextPosition();

    @Override
    protected final List<Predicate> buildPredicates(CriteriaBuilder cb, Root<StoredEventEntity> root,
                                                    Query<StoredEventRecord> query) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("tenantId"), EventStoreTenant.current()));
        JpaCriteriaQueries.filter(cb, root, predicates, query, this::persistenceProperty);
        return predicates;
    }

    @Override
    public final Optional<StoredEventEntity> findDataById(StoredEventEntityId id) {
        if (Objects.isNull(id) || !EventStoreTenant.current().equals(id.getTenantId())) {
            return Optional.empty();
        }
        return super.findDataById(id);
    }

    @Override
    public final Optional<StoredEventRecord> findFirst() {
        return findFirst(new StoredEventQuery());
    }

    @Override
    public final List<StoredEventRecord> findAll() {
        return findList(new StoredEventQuery());
    }

    @Override
    public final long count() {
        return count(new StoredEventQuery());
    }

    /** 新增只能写入当前租户，物理标识和审计由基础实体在持久化时生成。 */
    @Override
    public StoredEventEntity insertData(StoredEventEntity row) {
        if (!EventStoreTenant.current().equals(Objects.requireNonNull(row, "row").getTenantId())) {
            throw new IllegalArgumentException("Event tenant does not match the current tenant");
        }
        return super.insertData(row);
    }

    // 批量和按主键的操作最终进入单条写入路径。历史不可覆盖，也不能通过条件更新绕过实体回调。
    @Override
    public final StoredEventRecord save(StoredEventRecord record) {
        throw appendOnly();
    }

    @Override
    public final StoredEventRecord insertOrUpdate(StoredEventRecord record) {
        throw appendOnly();
    }

    @Override
    public final StoredEventRecord updateById(StoredEventRecord record) {
        throw appendOnly();
    }

    @Override
    public final Optional<StoredEventEntity> updateDataById(StoredEventEntityId id, StoredEventEntity row) {
        throw appendOnly();
    }

    @Override
    public final int deleteDataById(StoredEventEntityId id) {
        throw appendOnly();
    }

    @Override
    public final boolean update(AggregateRoot<?> aggregate, Query<StoredEventRecord> query) {
        throw appendOnly();
    }

    @Override
    public final boolean deleteByQuery(Query<StoredEventRecord> query) {
        throw appendOnly();
    }

    private static UnsupportedOperationException appendOnly() {
        return new UnsupportedOperationException("Use EventStore.append to write event history");
    }
}
