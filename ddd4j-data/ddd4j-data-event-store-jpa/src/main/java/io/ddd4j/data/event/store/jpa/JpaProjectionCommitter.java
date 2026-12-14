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
package io.ddd4j.data.event.store.jpa;

import io.ddd4j.core.cqrs.readmodel.ProjectionCommitResult;
import io.ddd4j.core.cqrs.readmodel.ProjectionCommitter;
import io.ddd4j.core.cqrs.readmodel.ProjectionConcurrentModificationException;
import io.ddd4j.core.cqrs.readmodel.ProjectionWork;
import io.ddd4j.data.event.store.jpa.entity.ProjectionPositionEntity;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import jakarta.persistence.EntityManager;

import java.util.List;
import java.util.Objects;

/**
 * 使用同一 JPA 事务与条件 UPDATE 提交投影视图和检查点。
 *
 * <p>viewWork 执行后再次校验旧位置，发现并发推进时抛出异常强制整个事务回滚，
 * 防止已执行的视图副作用被错误提交。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class JpaProjectionCommitter implements ProjectionCommitter {

    /**
     * 宿主提供并负责关闭的实体管理器。
     */
    private final EntityManager entityManager;

    /**
     * 使用调用方当前事务绑定的实体管理器。
     *
     * @param entityManager 投影视图与检查点共享的实体管理器
     */
    public JpaProjectionCommitter(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
    }

    /**
     * 在同一事务内校验位置、执行视图工作并条件推进检查点。
     *
     * @param streamId         投影流标识
     * @param expectedPosition 本批次开始时的期望位置
     * @param nextPosition     下次从事件存储读取的起点
     * @param viewWork         与检查点处于同一事务的视图写入操作
     * @return 本批次成功提交或因位置变化而跳过的结果
     */
    @Override
    public ProjectionCommitResult commit(String streamId, long expectedPosition, long nextPosition,
                                         ProjectionWork viewWork) {
        Objects.requireNonNull(streamId, "streamId must not be null");
        Objects.requireNonNull(viewWork, "viewWork must not be null");
        if (expectedPosition < 0 || nextPosition < 0) {
            throw new IllegalArgumentException("projection positions must not be negative");
        }
        JpaAggregateRepository.requireTransaction(entityManager, "Projection commit requires an active transaction");
        List<Long> positions = entityManager.createQuery(
                        "select p.nextEventNumber from ProjectionPositionEntity p where p.streamId = :streamId",
                        Long.class)
                .setParameter("streamId", streamId)
                .getResultList();
        Long current = positions.isEmpty() ? null : positions.get(0);
        if (Objects.isNull(current) && expectedPosition != 0L) {
            return ProjectionCommitResult.SUPERSEDED;
        }
        if (Objects.nonNull(current) && current != expectedPosition) {
            return ProjectionCommitResult.SUPERSEDED;
        }

        viewWork.run();
        entityManager.flush();
        if (Objects.isNull(current)) {
            entityManager.persist(new ProjectionPositionEntity(streamId, nextPosition));
            entityManager.flush();
            return ProjectionCommitResult.COMMITTED;
        }
        if (nextPosition > current) {
            int updated = entityManager.createQuery(
                            "update ProjectionPositionEntity p set p.nextEventNumber = :next "
                                    + "where p.streamId = :streamId and p.nextEventNumber = :expected")
                    .setParameter("next", nextPosition)
                    .setParameter("streamId", streamId)
                    .setParameter("expected", expectedPosition)
                    .executeUpdate();
            if (updated != 1) {
                throw new ProjectionConcurrentModificationException(streamId, expectedPosition);
            }
        }
        return ProjectionCommitResult.COMMITTED;
    }
}
