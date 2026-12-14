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

import io.ddd4j.data.event.store.jpa.repository.JpaStoredEventRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.LockModeType;
import jakarta.persistence.NoResultException;

import java.util.Objects;

/**
 * 基于 {@link EntityManager} 的 {@link JpaStoredEventRepository} 实现。
 *
 * <p>纯 JPA 实现，不依赖 Spring Data 或任何特定 JPA 提供者。
 * 通用读写均继承父类，只有跨租户的全局位置锁和位置分配使用专属 JPQL。
 *
 * <p>每个非空批次先由 {@link #lockLatestPosition()} 锁住已有的末行，
 * 再由 {@link #nextPosition()} 读取包含本事务写入的全局最大位置并加一。
 * 空表无行可锁。并发分配冲突由 {@code uk_event_store_position} 阻止，
 * 调用方须回滚整个事务，重试时重新校验流版本。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
public class JpaStoredEventRepositoryImpl extends JpaStoredEventRepository {

    private static final long serialVersionUID = 1L;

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

    /** {@inheritDoc} */
    @Override
    public void lockLatestPosition() {
        entityManager.createQuery("select e.position from StoredEventEntity e order by e.position desc", Long.class)
                .setMaxResults(1)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
    }

    /** {@inheritDoc} */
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
}
