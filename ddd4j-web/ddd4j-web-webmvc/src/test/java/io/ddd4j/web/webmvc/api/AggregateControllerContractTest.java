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
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class AggregateControllerContractTest implements AggregateController {

    /**
     * 旧版控制器定位测试聚合的注册名称。
     */
    private static final String MODEL = "legacy-contract";

    /**
     * 用于核对控制器委托路径和调用次数的测试仓储。
     */
    private Repository<LegacyAggregate, Serializable> repository;

    /**
     * 使用显式泛型解析当前请求仓储的聚合控制器。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class TypedController extends CRUDController<LegacyAggregate, LegacyQuery> {
    }

    /**
     * 类型化控制器在每次请求的作用域内重新定位仓储。
     */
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

    /**
     * 类型化控制器更新时禁止新增不存在的记录。
     */
    @Test
    void typedControllerMustUseUpdateOnly() {
        val aggregate = new LegacyAggregate();
        new TypedController().update(aggregate);
        verify(repository).updateById(aggregate);
        verify(repository, never()).save(any());
    }

    /**
     * 类型化控制器一次委托批量操作并保留基础仓储支持。
     */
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

    /**
     * 将测试聚合及其仓储绑定到当前查询作用域。
     */
    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        repository = Mockito.mock(Repository.class);
        MappingKit.map("MODEL_NAME", MODEL, LegacyAggregate.class);
        MappingKit.map("MODEL_QUERY", LegacyAggregate.class, LegacyQuery.class);
        RepositoryRegistry.register(LegacyAggregate.class, LegacyQuery.class, repository);
    }

    /**
     * 清除控制器测试登记的仓储和类型映射。
     */
    @AfterEach
    void tearDown() {
        RepositoryRegistry.unregister(LegacyAggregate.class);
        RepositoryRegistry.unregisterQuery(LegacyQuery.class);
    }

    /**
     * 更新入口只修改已有记录，缺失时不执行新增。
     */
    @Test
    void updateMustUseUpdateOnlyInsteadOfUpsert() {
        update(MODEL, ImmutableMap.of("id", "order-1"));

        verify(repository).updateById(any(LegacyAggregate.class));
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    /**
     * 保存入口显式委托新增或更新操作。
     */
    @Test
    void saveMustUseExplicitUpsert() {
        save(MODEL, ImmutableMap.of("id", "order-1"));

        verify(repository).insertOrUpdate(any(LegacyAggregate.class));
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    /**
     * 批量保存只调用批量接口，避免逐条保存。
     */
    @Test
    void saveBatchMustUseBatchPortInsteadOfIndividualSaves() {
        saveBatch(MODEL, ImmutableList.of(ImmutableMap.of("id", "order-1"), ImmutableMap.of("id", "order-2")));

        verify(repository).saveBatch(anyCollection());
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    /**
     * 批量更新委托批量更新接口，避免逐条保存。
     */
    @Test
    void updateBatchMustUseBatchUpdatePortInsteadOfIndividualSaves() {
        updateBatch(MODEL, ImmutableList.of(ImmutableMap.of("id", "order-1"), ImmutableMap.of("id", "order-2")));

        verify(repository).updateBatchById(anyCollection());
        verify(repository, never()).save(any(LegacyAggregate.class));
    }

    /**
     * 测试用聚合，包含 Map 绑定所需的 JavaBean 属性。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class LegacyAggregate extends AggregateRoot<String> {
        /**
         * 当前测试记录的标识。
         */
        private String id;

        /**
         * 读取该聚合的业务标识。
         *
         * @return 用于仓储定位的聚合键
         */
        @Override
        public String id() {
            return id;
        }

        /**
         * 读取记录的主键。
         *
         * @return 当前记录标识
         */
        public String getId() {
            return id;
        }

        /**
         * 为测试聚合指定标识。
         *
         * @param id 当前用例使用的记录标识
         */
        public void setId(String id) {
            this.id = id;
        }
    }

    /**
     * 测试用查询类型，验证模型到查询的注册关系。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class LegacyQuery extends Query<LegacyAggregate> {
    }
}
