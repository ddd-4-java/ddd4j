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
import java.util.Collections;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证旧查询后缀被转换成受控的 Lambda 条件，而不是字符串拼接或直接透传 SQL。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class LegacyQueryBinderTest {

    /**
     * 清除旧版查询用例设置的映射和上下文。
     */
    @AfterEach
    void tearDown() {
        RepositoryRegistry.unregister(LegacyAggregate.class);
        RepositoryRegistry.unregisterQuery(LegacyQuery.class);
    }

    /**
     * 旧版字段后缀能够转换为 Lambda 查询条件。
     */
    @Test
    void shouldBindLegacySuffixesToLambdaConditions() {
        LegacyQuery query = new LegacyQuery();
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 0, 0);

        LegacyQueryBinder.bind(query, LegacyAggregate.class,
                ImmutableMap.of("nameLike", "alice", "idIn", "1,2", "createdAtStart", start, "ageMinEq", 18),
                ImmutableSet.of("name", "id", "createdAt", "age"));

        assertThat(query.getWhereConditions())
                .extracting(LambdaCondition::property, LambdaCondition::getOperator)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("name", "LIKE"),
                        org.assertj.core.groups.Tuple.tuple("id", "IN"),
                        org.assertj.core.groups.Tuple.tuple("createdAt", ">="),
                        org.assertj.core.groups.Tuple.tuple("age", ">="));
        assertThat(query.getWhereConditions())
                .filteredOn(condition -> condition.property().equals("id"))
                .singleElement()
                .satisfies(condition -> assertThat(condition.getValue()).isEqualTo(ImmutableList.of("1", "2")));
    }

    /**
     * 绑定降序规则并忽略空集合条件。
     */
    @Test
    void shouldBindDescendingSortAndIgnoreEmptyInCollection() {
        LegacyQuery query = new LegacyQuery();

        LegacyQueryBinder.bind(query, LegacyAggregate.class,
                ImmutableMap.of("orderBys", "createdAt_desc", "idIn", ""),
                ImmutableSet.of("id", "createdAt"));

        assertThat(query.getOrderByConditions())
                .singleElement()
                .satisfies(condition -> {
                    assertThat(condition.property()).isEqualTo("createdAt");
                    assertThat(condition.getOperator()).isEqualTo("DESC");
                });
        assertThat(query.getWhereConditions()).isEmpty();
    }

    /**
     * 业务排序别名仍须符合入口的字段白名单。
     */
    @Test
    void businessSortAliasesStillRequireTheEndpointAllowList() {
        val query = new LegacyQuery();
        LegacyQueryBinder.bind(query, LegacyAggregate.class, ImmutableMap.of("orderBys", "created_at_desc"), ImmutableSet.of("createdAt"));
        assertThat(query.getOrderByConditions()).extracting(LambdaCondition::property).containsExactly("createdAt");
        assertThatThrownBy(() -> LegacyQueryBinder.bind(query, LegacyAggregate.class,
                ImmutableMap.of("orderBys", "created_at_desc,age_asc"), ImmutableSet.of("createdAt")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(query.getOrderByConditions()).hasSize(1);
    }

    /**
     * 拒绝未知属性和原始 SQL 片段。
     */
    @Test
    void shouldRejectUnknownPropertyAndRawSqlFragments() {
        LegacyQuery unknown = new LegacyQuery();
        assertThatThrownBy(() -> LegacyQueryBinder.bind(unknown, LegacyAggregate.class,
                ImmutableMap.of("passwordLike", "secret"), Collections.singleton("name")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("password");

        LegacyQuery rawSql = new LegacyQuery();
        assertThatThrownBy(() -> LegacyQueryBinder.bind(rawSql, LegacyAggregate.class,
                ImmutableMap.of("having", "count(*) > 1"), Collections.singleton("name")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("having");
    }

    /**
     * 严格唯一查询拒绝多条命中，原有首条查询语义保持不变。
     */
    @Test
    @SuppressWarnings("unchecked")
    void findExactlyOneMustRejectMultipleRowsButKeepLegacyFirstSemantics() {
        io.ddd4j.core.ddd.repository.Repository<LegacyAggregate, Serializable> repository =
                Mockito.mock(io.ddd4j.core.ddd.repository.Repository.class);
        LegacyAggregate first = new LegacyAggregate();
        first.setId("first");
        LegacyAggregate second = new LegacyAggregate();
        second.setId("second");
        Mockito.when(repository.findList(Mockito.any())).thenReturn(ImmutableList.of(first, second));
        Mockito.when(repository.findFirst(Mockito.any())).thenReturn(java.util.Optional.of(first));
        RepositoryRegistry.register(LegacyAggregate.class, LegacyQuery.class, repository);
        LegacyQuery query = new LegacyQuery();

        assertThatThrownBy(query::findExactlyOne)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exactly one");
        assertThat(query.one()).isSameAs(first);
        assertThat(query.first()).isSameAs(first);
    }

    /**
     * 测试用聚合属性，覆盖文本、时间和数值条件的白名单。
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
         * 在属性映射或查询中使用的名称。
         */
        private String name;
        /**
         * 记录的创建时间。
         */
        private LocalDateTime createdAt;
        /**
         * 旧版请求绑定数值条件时使用的年龄属性。
         */
        private Integer age;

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
         * 为测试聚合指定标识。
         *
         * @param id 当前用例使用的记录标识
         */
        public void setId(String id) {
            this.id = id;
        }

        /**
         * 暴露可由旧版查询绑定的名称属性。
         *
         * @return 聚合名称
         */
        public String getName() {
            return name;
        }

        /**
         * 暴露可用于时间范围筛选的创建时间。
         *
         * @return 聚合创建时间
         */
        public LocalDateTime getCreatedAt() {
            return createdAt;
        }

        /**
         * 暴露可用于数值条件的年龄属性。
         *
         * @return 年龄值
         */
        public Integer getAge() {
            return age;
        }
    }

    /**
     * 测试用查询类型。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class LegacyQuery extends Query<LegacyAggregate> {
    }

}
