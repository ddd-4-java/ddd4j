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
import io.ddd4j.core.cqrs.readmodel.ProjectionConcurrentModificationException;
import io.ddd4j.data.event.store.jpa.entity.ProjectionPositionEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 使用真实 JPA 事务验证投影视图与检查点的条件提交和竞争回滚。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class JpaProjectionCommitterTest {

    /**
     * 用于核对投影检查点的事件流。
     */
    private static final String STREAM = "orders";
    /**
     * 记录视图更新进度的标识。
     */
    private static final String VIEW = "orders-read-model";
    /**
     * 为相互独立的测试事务提供实体管理器的工厂。
     */
    private EntityManagerFactory entityManagerFactory;

    /**
     * 为本轮用例建立隔离的数据库访问环境。
     */
    @BeforeEach
    void setUp() {
        entityManagerFactory = Persistence.createEntityManagerFactory("ddd4j-event-store-test");
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        entityManager.createQuery("delete from ProjectionPositionEntity").executeUpdate();
        entityManager.getTransaction().commit();
        entityManager.close();
    }

    /**
     * 关闭本轮测试创建的实体管理器工厂。
     */
    @AfterEach
    void tearDown() {
        entityManagerFactory.close();
    }

    /**
     * 首次提交将检查点和视图写在同一事务中。
     */
    @Test
    void firstCommitMustInsertCheckpointAndViewInSameTransaction() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();

        ProjectionCommitResult result = new JpaProjectionCommitter(entityManager)
                .commit(STREAM, 0L, 11L, () -> updateView(entityManager, VIEW, 11L));
        entityManager.getTransaction().commit();
        entityManager.close();

        assertThat(result).isEqualTo(ProjectionCommitResult.COMMITTED);
        assertThat(position(STREAM)).isEqualTo(11L);
        assertThat(position(VIEW)).isEqualTo(11L);
    }

    /**
     * 视图操作失败时同时回滚检查点和视图。
     */
    @Test
    void viewFailureMustRollbackCheckpointAndView() {
        seed(STREAM, 5L);
        seed(VIEW, 5L);
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();

        assertThatThrownBy(() -> new JpaProjectionCommitter(entityManager)
                .commit(STREAM, 5L, 11L, () -> {
                    updateView(entityManager, VIEW, 11L);
                    throw new IllegalStateException("view failed");
                })).isInstanceOf(IllegalStateException.class).hasMessage("view failed");
        entityManager.getTransaction().rollback();
        entityManager.close();

        assertThat(position(STREAM)).isEqualTo(5L);
        assertThat(position(VIEW)).isEqualTo(5L);
    }

    /**
     * 期望位置已过期时不执行视图操作。
     */
    @Test
    void staleExpectedPositionMustNotRunViewWork() {
        seed(STREAM, 11L);
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        AtomicBoolean called = new AtomicBoolean();

        ProjectionCommitResult result = new JpaProjectionCommitter(entityManager)
                .commit(STREAM, 7L, 19L, () -> called.set(true));
        entityManager.getTransaction().commit();
        entityManager.close();

        assertThat(result).isEqualTo(ProjectionCommitResult.SUPERSEDED);
        assertThat(called).isFalse();
        assertThat(position(STREAM)).isEqualTo(11L);
    }

    /**
     * 视图操作后检测到检查点竞争时撤销本批变更。
     */
    @Test
    void advanceAfterViewWorkMustRollbackViewSideEffects() {
        seed(STREAM, 5L);
        seed(VIEW, 5L);
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();

        assertThatThrownBy(() -> new JpaProjectionCommitter(entityManager)
                .commit(STREAM, 5L, 11L, () -> {
                    updateView(entityManager, VIEW, 11L);
                    seed(STREAM, 7L);
                })).isInstanceOf(ProjectionConcurrentModificationException.class);
        entityManager.getTransaction().rollback();
        entityManager.close();

        assertThat(position(STREAM)).isEqualTo(7L);
        assertThat(position(VIEW)).isEqualTo(5L);
    }

    /**
     * 在投影事务中写入本批视图位置。
     *
     * @param entityManager 当前持久化上下文的实体管理器
     * @param streamId      测试投影流的标识
     * @param nextPosition  本批提交后的下一读取位置
     */
    private void updateView(EntityManager entityManager, String streamId, long nextPosition) {
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        if (Objects.isNull(entity)) {
            entityManager.persist(new ProjectionPositionEntity(streamId, nextPosition));
        } else {
            entity.setNextEventNumber(nextPosition);
        }
        entityManager.flush();
    }

    /**
     * 为本轮提交预置投影进度。
     *
     * @param streamId     测试投影流的标识
     * @param nextPosition 本批提交后的下一读取位置
     */
    private void seed(String streamId, long nextPosition) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        updateView(entityManager, streamId, nextPosition);
        entityManager.getTransaction().commit();
        entityManager.close();
    }

    /**
     * 从存储回读已提交的处理位置。
     *
     * @param streamId 测试投影流的标识
     * @return 本轮操作后实际保存的位置
     */
    private long position(String streamId) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }
}
