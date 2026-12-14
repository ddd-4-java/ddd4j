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

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * JPA 聚合仓储契约。在 Core 的聚合读写和模型映射之上提供实体操作及限量查询。
 *
 * <p>业务仓储可直接继承 {@link io.ddd4j.data.jpa.repository.impl.BaseRepositoryImpl}。
 * 专用仓储接口只需固定四个类型并声明特有的操作。写入使用调用方的实体管理器，
 * 独立事务由调用方显式选择 {@link #executeIndependent}。</p>
 *
 * @param <M>  领域聚合类型
 * @param <P>  JPA 持久化实体类型
 * @param <Q>  聚合的默认查询类型
 * @param <ID> JPA 主键类型，可以是复合主键
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface JpaAggregateRepository<M extends AggregateRoot<?>, P, Q extends Query<M>, ID extends Serializable>
        extends AggregateCrudRepository<M, ID>, DomainObjectMapper<M, P>, Serializable {

    /**
     * 允许已加入的托管事务或活动的资源本地事务。仅支持 JTA 的调用方需单独检查是否加入事务。
     *
     * @param entityManager 当前工作单元
     * @param message       缺少事务时的诊断信息
     */
    static void requireTransaction(EntityManager entityManager, String message) {
        Objects.requireNonNull(entityManager, "entityManager must not be null");
        if (!hasActiveBusinessTransaction(entityManager)) {
            throw new IllegalStateException(message);
        }
    }

    /**
     * 检查实体管理器是否已参与调用方的事务。
     *
     * @param entityManager 当前持久化上下文的实体管理器
     * @return 已加入事务或本地事务处于活动状态时为 {@code true}
     */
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
     *
     * @param entityManager 未开启本地事务的实体管理器
     * @param conflict      活动事务与当前操作冲突时的诊断信息
     * @param action        本次独立操作
     * @param <T>           返回类型
     * @return 提交成功后的结果
     */
    static <T> T executeIndependent(EntityManager entityManager, String conflict, Supplier<T> action) {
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
     * 保留筛选和排序条件，最多读取指定条数的聚合，无需计算总数。
     *
     * @param query 查询条件及排序
     * @param limit 最大返回条数
     * @return 按查询顺序排列的聚合
     * @throws IllegalArgumentException 条数上限小于一时
     */
    List<M> findList(Query<M> query, int limit);

    /**
     * 按实体主键读取当前仓储可见的持久化对象。
     *
     * @param id 实体主键
     * @return 对应实体，不可见或不存在时为空
     */
    Optional<P> findDataById(ID id);

    /**
     * 在当前持久化上下文中新增实体，事务边界由调用方控制。
     *
     * @param row 待新增的实体
     * @return 持久化后的实体
     */
    P insertData(P row);

    /**
     * 将可写业务字段应用到已存在的实体。
     *
     * @param id  目标实体主键
     * @param row 提供新值的实体
     * @return 更新后的实体，未命中时为空
     * @throws UnsupportedOperationException 仓储仅允许追加时
     */
    Optional<P> updateDataById(ID id, P row);

    /**
     * 按仓储的删除策略移除指定主键对应的可见记录。
     *
     * @param id 目标实体主键
     * @return 本次影响的行数
     * @throws UnsupportedOperationException 仓储仅允许追加时
     */
    int deleteDataById(ID id);
}
