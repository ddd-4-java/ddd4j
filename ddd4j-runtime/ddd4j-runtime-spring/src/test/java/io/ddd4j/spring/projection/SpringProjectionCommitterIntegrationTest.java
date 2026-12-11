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
package io.ddd4j.spring.projection;

import java.util.Collections;
import io.ddd4j.core.cqrs.readmodel.EventChunk;
import io.ddd4j.core.cqrs.readmodel.EventChunkReader;
import io.ddd4j.core.cqrs.readmodel.NoopProjectionMetrics;
import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionRunner;
import io.ddd4j.core.cqrs.readmodel.ProjectionService;
import io.ddd4j.core.cqrs.readmodel.ProjectionView;
import io.ddd4j.data.projection.jpa.ProjectionPositionEntity;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 使用真实 ProjectionRunner 与 Spring 事务验证条件提交，而不是仅验证 Committer 接口。
 */
class SpringProjectionCommitterIntegrationTest {

    private static final String STREAM = "orders";
    private static final String VIEW = "orders-read-model";

    @Test
    void runnerMustCommitViewAndCheckpointInOneTransaction() {
        EntityManagerFactory factory = factory();
        seed(factory, STREAM, 5L);
        ProjectionRunner<String> runner = runner(factory, service(factory, null), 11L);

        runner.runOnce(view(() -> updateView(factory, VIEW, 11L)));

        assertThat(position(factory, STREAM)).isEqualTo(11L);
        assertThat(position(factory, VIEW)).isEqualTo(11L);
        factory.close();
    }

    @Test
    void runnerMustSkipViewWorkWhenPositionWasAlreadyAdvanced() {
        EntityManagerFactory factory = factory();
        seed(factory, STREAM, 11L);
        AtomicBoolean called = new AtomicBoolean();
        ProjectionRunner<String> runner = runner(factory, service(factory, 7L), 19L);

        runner.runOnce(view(() -> called.set(true)));

        assertThat(called).isFalse();
        assertThat(position(factory, STREAM)).isEqualTo(11L);
        factory.close();
    }

    @Test
    void runnerMustRollbackViewAndCheckpointWhenViewFails() {
        EntityManagerFactory factory = factory();
        seed(factory, STREAM, 5L);
        seed(factory, VIEW, 5L);
        ProjectionRunner<String> runner = runner(factory, service(factory, null), 11L);

        assertThatThrownBy(() -> runner.runOnce(view(() -> {
            updateView(factory, VIEW, 11L);
            throw new IllegalStateException("view failed");
        }))).isInstanceOf(IllegalStateException.class).hasMessage("view failed");

        assertThat(position(factory, STREAM)).isEqualTo(5L);
        assertThat(position(factory, VIEW)).isEqualTo(5L);
        factory.close();
    }

    private ProjectionRunner<String> runner(EntityManagerFactory factory, ProjectionService service, long nextPosition) {
        EventChunkReader<String> reader = (streamId, from, size, types) ->
                new EventChunk<>(Collections.singletonList("event"), nextPosition);
        return new ProjectionRunner<>(service, reader, NoopProjectionMetrics.INSTANCE,
                new SpringProjectionCommitter(factory, new JpaTransactionManager(factory)));
    }

    private ProjectionView<String> view(Runnable work) {
        return new ProjectionView<String>() {
            @Override
            public String getName() {
                return STREAM;
            }

            @Override
            public String getCron() {
                return "";
            }

            @Override
            public Collection<String> getEventTypes() {
                return Collections.singleton("event");
            }

            @Override
            public void handleEvents(Collection<String> events) {
                work.run();
            }
        };
    }

    private ProjectionService service(EntityManagerFactory factory, Long readPosition) {
        return new ProjectionService() {
            @Override
            public long readProjectionPosition(String streamId) {
                return Objects.isNull(readPosition) ? position(factory, streamId) : readPosition;
            }

            @Override
            public ProjectionPosition updateProjectionPosition(String streamId, long nextEventNumber) {
                throw new UnsupportedOperationException("committer must own checkpoint updates");
            }

            @Override
            public void resetProjectionPosition(String streamId) {
                throw new UnsupportedOperationException("not used in this test");
            }
        };
    }

    private void updateView(EntityManagerFactory factory, String streamId, long nextPosition) {
        EntityManager entityManager = SharedEntityManagerCreator.createSharedEntityManager(factory);
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        if (Objects.isNull(entity)) {
            entityManager.persist(new ProjectionPositionEntity(streamId, nextPosition));
        } else {
            entity.setNextEventNumber(nextPosition);
        }
        entityManager.flush();
    }

    private void seed(EntityManagerFactory factory, String streamId, long nextPosition) {
        EntityManager entityManager = factory.createEntityManager();
        entityManager.getTransaction().begin();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        if (Objects.isNull(entity)) {
            entityManager.persist(new ProjectionPositionEntity(streamId, nextPosition));
        } else {
            entity.setNextEventNumber(nextPosition);
        }
        entityManager.getTransaction().commit();
        entityManager.close();
    }

    private long position(EntityManagerFactory factory, String streamId) {
        EntityManager entityManager = factory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }

    private EntityManagerFactory factory() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("io.ddd4j.data.projection.jpa");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
        factoryBean.afterPropertiesSet();
        return factoryBean.getObject();
    }
}
