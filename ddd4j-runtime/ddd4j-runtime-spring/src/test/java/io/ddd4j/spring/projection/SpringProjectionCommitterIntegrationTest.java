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
import io.ddd4j.data.event.store.jpa.entity.ProjectionPositionEntity;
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
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SpringProjectionCommitterIntegrationTest {

    /**
     * 用于核对投影检查点的事件流。
     */
    private static final String STREAM = "orders";
    /**
     * 记录视图更新进度的标识。
     */
    private static final String VIEW = "orders-read-model";

    /**
     * 运行器在同一事务中提交视图与检查点。
     */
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

    /**
     * 检查点已被其他运行器推进时跳过视图处理。
     */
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

    /**
     * 视图处理失败时运行器回滚本批视图与检查点。
     */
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

    /**
     * 装配本次视图更新和检查点提交使用的投影运行器。
     *
     * @param factory      本轮投影操作使用的实体管理器工厂
     * @param service      负责读取本批事件的投影服务
     * @param nextPosition 本批提交后的下一读取位置
     * @return 可执行单批投影的运行器
     */
    private ProjectionRunner<String> runner(EntityManagerFactory factory, ProjectionService service, long nextPosition) {
        EventChunkReader<String> reader = (streamId, from, size, types) ->
                new EventChunk<>(Collections.singletonList("event"), nextPosition);
        return new ProjectionRunner<>(service, reader, NoopProjectionMetrics.INSTANCE,
                new SpringProjectionCommitter(factory, new JpaTransactionManager(factory)));
    }

    /**
     * 将测试指定的写入操作包装为投影视图。
     *
     * @param work 收到事件后执行的视图操作
     * @return 执行该写入操作的视图
     */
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

    /**
     * 以指定的起点模拟本批事件的读取。
     *
     * @param factory      本轮投影操作使用的实体管理器工厂
     * @param readPosition 测试批次开始读取的位置
     * @return 本次提交使用的投影服务
     */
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

    /**
     * 在投影事务中写入本批视图位置。
     *
     * @param factory      本轮投影操作使用的实体管理器工厂
     * @param streamId     测试投影流的标识
     * @param nextPosition 本批提交后的下一读取位置
     */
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

    /**
     * 为本轮提交预置投影进度。
     *
     * @param factory      本轮投影操作使用的实体管理器工厂
     * @param streamId     测试投影流的标识
     * @param nextPosition 本批提交后的下一读取位置
     */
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

    /**
     * 从存储回读已提交的处理位置。
     *
     * @param factory  本轮投影操作使用的实体管理器工厂
     * @param streamId 测试投影流的标识
     * @return 本轮操作后实际保存的位置
     */
    private long position(EntityManagerFactory factory, String streamId) {
        EntityManager entityManager = factory.createEntityManager();
        ProjectionPositionEntity entity = entityManager.find(ProjectionPositionEntity.class, streamId);
        entityManager.close();
        return Objects.isNull(entity) ? -1L : entity.getNextEventNumber();
    }

    /**
     * 为当前用例建立独立的持久化工厂。
     *
     * @return 负责创建测试实体管理器的工厂
     */
    private EntityManagerFactory factory() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("io.ddd4j.data.event.store.jpa.entity");
        factoryBean.setPersistenceUnitPostProcessors(unit -> {
            unit.getManagedClassNames().clear();
            unit.addManagedClassName(ProjectionPositionEntity.class.getName());
        });
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
        factoryBean.afterPropertiesSet();
        return factoryBean.getObject();
    }
}
