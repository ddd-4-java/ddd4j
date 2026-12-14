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
package io.ddd4j.data.projection.jpa;

import io.ddd4j.core.cqrs.readmodel.ProjectionCommitResult;
import io.ddd4j.core.cqrs.readmodel.ProjectionConcurrentModificationException;
import io.ddd4j.data.projection.jpa.entity.ProjectionPositionEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 使用真实 PostgreSQL 验证投影视图和检查点的条件原子提交。
 */
@Testcontainers(disabledWithoutDocker = true)
class JpaProjectionCommitterPostgresIT {

    private static final String STREAM = "orders";
    private static final String VIEW = "orders-read-model";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void setUp() {
        entityManagerFactory = Persistence.createEntityManagerFactory("ddd4j-event-store-test", Map.of(
                "jakarta.persistence.jdbc.driver", "org.postgresql.Driver",
                "jakarta.persistence.jdbc.url", POSTGRES.getJdbcUrl(),
                "jakarta.persistence.jdbc.user", POSTGRES.getUsername(),
                "jakarta.persistence.jdbc.password", POSTGRES.getPassword(),
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.hbm2ddl.auto", "create-drop"));
    }

    @AfterEach
    void tearDown() {
        entityManagerFactory.close();
    }

    @Test
    void firstCommitInsertsPostgresViewAndCheckpointTogether() {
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

    @Test
    void postgresViewFailureRollsBackBothChanges() {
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

    @Test
    void stalePostgresPositionSkipsViewWork() {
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

    @Test
    void postgresPositionAdvanceDuringViewWorkRollsBackView() {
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

    private void updateView(EntityManager entityManager, String streamId, long nextPosition) {
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        if (Objects.isNull(entity)) {
            entityManager.persist(new ProjectionPositionEntity(streamId, nextPosition));
        } else {
            entity.setNextEventNumber(nextPosition);
        }
        entityManager.flush();
    }

    private void seed(String streamId, long nextPosition) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        updateView(entityManager, streamId, nextPosition);
        entityManager.getTransaction().commit();
        entityManager.close();
    }

    private long position(String streamId) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }
}
