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
package io.ddd4j.web.webmvc.api;

import lombok.val;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.kit.lang.MappingKit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 固定旧通用 CRUD 端点的写入语义，避免以统一 save 模糊 update、upsert 与批量边界。
 */
class AggregateControllerContractTest implements AggregateController {

    private static final String MODEL = "legacy-contract";

    private Repository<LegacyAggregate, Serializable> repository;

    static class TypedController extends CRUDController<LegacyAggregate, LegacyQuery> {
    }

    @Test
    @SuppressWarnings("unchecked")
    void typedControllerMustResolveRepositoryInEachRequestScope() {
        val controller = new TypedController();
        Repository<LegacyAggregate, Serializable> scoped = Mockito.mock(Repository.class);
        controller.detail("first");
        RepositoryRegistry.withRepository(LegacyAggregate.class, scoped, () -> controller.detail("second"));
        controller.detail("third");

        verify(repository).findById("first");
        verify(scoped).findById("second");
        verify(repository).findById("third");
        verify(repository, never()).findById("second");
    }

    @Test
    void typedControllerMustUseUpdateOnly() {
        val aggregate = new LegacyAggregate();
        new TypedController().update(aggregate);
        verify(repository).updateById(aggregate);
        verify(repository, never()).save(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void typedControllerUsesOneBatchAndKeepsBasicRepositorySupport() {
        val controller = new TypedController();
        val models = ImmutableList.of(new LegacyAggregate(), new LegacyAggregate());
        AggregateCrudRepository<LegacyAggregate, Serializable> scoped = Mockito.mock(AggregateCrudRepository.class);
        RepositoryRegistry.withRepository(LegacyAggregate.class, scoped, () -> {
            controller.saveBatch(models);
            return null;
        });
        verify(scoped).saveBatch(models);
        verify(scoped, never()).save(any());
        controller.saveBatch(models);
        models.forEach(model -> verify(repository).save(model));
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        repository = Mockito.mock(Repository.class);
        MappingKit.map("MODEL_NAME", MODEL, LegacyAggregate.class);
        MappingKit.map("MODEL_QUERY", LegacyAggregate.class, LegacyQuery.class);
        RepositoryRegistry.register(LegacyAggregate.class, LegacyQuery.class, repository);
    }

    @AfterEach
    void tearDown() {
        RepositoryRegistry.unregister(LegacyAggregate.class);
        RepositoryRegistry.unregisterQuery(LegacyQuery.class);
    }

    @Test
    void updateMustUseUpdateOnlyInsteadOfUpsert() {
        update(MODEL, ImmutableMap.of("id", "order-1"));

        verify(repository).updateById(any(LegacyAggregate.class));
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    @Test
    void saveMustUseExplicitUpsert() {
        save(MODEL, ImmutableMap.of("id", "order-1"));

        verify(repository).insertOrUpdate(any(LegacyAggregate.class));
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    @Test
    void saveBatchMustUseBatchPortInsteadOfIndividualSaves() {
        saveBatch(MODEL, ImmutableList.of(ImmutableMap.of("id", "order-1"), ImmutableMap.of("id", "order-2")));

        verify(repository).saveBatch(anyCollection());
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    @Test
    void updateBatchMustUseBatchUpdatePortInsteadOfIndividualSaves() {
        updateBatch(MODEL, ImmutableList.of(ImmutableMap.of("id", "order-1"), ImmutableMap.of("id", "order-2")));

        verify(repository).updateBatchById(anyCollection());
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    /**
     * 测试用聚合，包含 Map 绑定所需的 JavaBean 属性。
     */
    static class LegacyAggregate extends AggregateRoot<String> {
        private String id;

        @Override
        public String id() {
            return id;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }
    }

    /**
     * 测试用查询类型，验证模型到查询的注册关系。
     */
    static class LegacyQuery extends Query<LegacyAggregate> {
    }
}
