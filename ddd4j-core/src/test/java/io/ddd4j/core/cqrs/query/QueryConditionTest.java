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
package io.ddd4j.core.cqrs.query;

import lombok.val;
import com.google.common.collect.ImmutableList;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.core.ddd.model.AggregateRoot;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link Query} ORM 无关条件模型测试。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class QueryConditionTest {

    /**
     * IN 查询固定建条件时的有序快照，避免后续修改影响多次复用。
     */
    @Test
    void inConditionKeepsAnImmutableSnapshot() {
        String[] codes = {"A", "B", "A"};
        LambdaCondition condition = QueryField.parse("idIn").condition(Order.class, codes);
        codes[0] = "C";
        java.util.List<?> values = (java.util.List<?>) condition.value();
        assertThat(values).isEqualTo(java.util.Arrays.asList("A", "B"));
        assertThatThrownBy(values::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * 查询值对象保留访问方法、输入校验和 JSON 结构。
     *
     * @throws Exception 查询值对象的 JSON 读写失败时
     */
    @Test
    void queryValuesRetainAccessorsValidationAndJsonShape() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        QueryField field = QueryField.parse("statusNotIn");
        assertThat(field.property()).isEqualTo("status");
        assertThat(field.operator()).isEqualTo("NOT_IN");
        String fieldJson = "{\"property\":\"status\",\"operator\":\"NOT_IN\"}";
        assertThat(mapper.readTree(mapper.writeValueAsBytes(field))).isEqualTo(mapper.readTree(fieldJson));
        assertThat(mapper.readValue(fieldJson, QueryField.class)).isEqualTo(field).hasSameHashCodeAs(field);
        assertThat(field).hasToString("QueryField[property=status, operator=NOT_IN]");

        QueryProjection count = new QueryProjection(QueryProjection.Kind.COUNT, null, "total");
        String countJson = "{\"kind\":\"COUNT\",\"property\":null,\"alias\":\"total\"}";
        assertThat(mapper.readTree(mapper.writeValueAsBytes(count))).isEqualTo(mapper.readTree(countJson));
        assertThat(mapper.readValue(countJson, QueryProjection.class)).isEqualTo(count).hasSameHashCodeAs(count);
        assertThat(count).hasToString("QueryProjection[kind=COUNT, property=null, alias=total]");
        assertThatThrownBy(() -> new QueryProjection(QueryProjection.Kind.SUM, null, "sum"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.readValue(countJson.replace("total", "bad alias"), QueryProjection.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        assertThat(QueryField.class.getSuperclass()).isEqualTo(Object.class);
        assertThat(QueryProjection.class.getSuperclass()).isEqualTo(Object.class);
    }


    /**
     * 声明式字段与显式条件共同生效，复用查询时不重复追加。
     */
    @Test
    void declaredFieldsComposeWithExplicitConditionsWithoutAccumulatingOnReuse() {
        val query = new BusinessQuery();
        query.status = "OPEN";
        query.idIn = ImmutableList.of("A", "B");
        query.current(2).size(1).fills("appointments");
        query.isNotNull(Order::getCreatedAt);

        assertThat(query.getWhereConditions())
                .extracting(LambdaCondition::property, LambdaCondition::operator, LambdaCondition::value)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("status", "=", "OPEN"),
                        org.assertj.core.groups.Tuple.tuple("id", "IN", ImmutableList.of("A", "B")),
                        org.assertj.core.groups.Tuple.tuple("createdAt", "IS_NOT_NULL", null));
        query.status = "CLOSED";
        query.idIn = null;
        assertThat(query.getWhereConditions()).extracting(LambdaCondition::value)
                .containsExactlyInAnyOrder("CLOSED", null);
        val onlyFields = new BusinessQuery();
        onlyFields.status = "ACTIVE";
        assertThat(onlyFields.hasConditions()).isTrue();
    }

    /**
     * 业务排序键可按映射解析，遇到未知列时拒绝整组排序变更。
     */
    @Test
    void resolvesBusinessSortKeysWithoutAcceptingUnmappedColumnsOrPartialChanges() {
        val query = new OrderQuery();
        query.orderBy("created_at_desc", "status_asc");
        assertThat(query.getOrderByConditions()).extracting(LambdaCondition::property, LambdaCondition::operator)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("createdAt", "DESC"),
                        org.assertj.core.groups.Tuple.tuple("status", "ASC"));
        query.orderBy("createdAt_asc");
        assertThatThrownBy(() -> query.orderBy("id_asc", "not_mapped_desc"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> query.orderBy("lower(status)_desc"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(query.getOrderByConditions()).extracting(LambdaCondition::property).containsExactly("createdAt");
    }

    /**
     * 备选条件作为一组匹配，组内每个属性都经过校验。
     */
    @Test
    void matchesAlternativesAsOneGroupAndChecksEveryProperty() {
        val query = new OrderQuery();
        query.keyword("statusLike,id", "paid");
        assertThat(query.hasConditions()).isTrue();
        assertThat(query.getOrConditions()).extracting(LambdaCondition::operator).containsExactly("LIKE", "=");
        query.keyword("statusLike,id", "new");
        query.ors("statusLike", "fixed", "idIn", ImmutableList.of("A", "B"));
        assertThat(query.getOrConditions()).extracting(LambdaCondition::value)
                .containsExactlyInAnyOrder("fixed", ImmutableList.of("A", "B"), "new");
        assertThat(query.getWhereConditions()).isEmpty();
        assertThatThrownBy(() -> query.keyword("id,secret", "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> query.ors("status", "a", "id"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> query.ors("idIn", ImmutableList.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 分组结果拒绝未知名称和有歧义的别名。
     */
    @Test
    void groupedResultsRequireKnownNamesAndUnambiguousAliases() {
        val query = new OrderQuery();
        query.selectAs(Order::getStatus, "state").selectCount("quantity").groupBy(Order::getStatus);
        assertThat(query.getProjections()).extracting(QueryProjection::alias).containsExactly("state", "quantity");
        assertThat(query.hasSelect()).isTrue();
        assertThatThrownBy(query::requireEntityQuery).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrderQuery().selectAs(Order::getStatus, "state").selectCount("total")
                .getProjections()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrderQuery().selectCount("total").selectCount("TOTAL").getProjections())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrderQuery().selectCount("count(*) as x").getProjections())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrderQuery().selectCount("total").having("count(*) > 1").getProjections())
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 忽略空搜索词并去除逗号分隔值和集合中的重复条件。
     */
    @Test
    void ignoresEmptySearchTermsAndDeduplicatesCsvAndCollectionFilters() {
        val query = new SearchQuery();
        query.idIn = "A, B,,A";
        query.statusNotIn = ImmutableList.of("cancelled", "paid", "cancelled");
        query.statusLike = "";
        assertThat(query.getWhereConditions()).extracting(LambdaCondition::value)
                .containsExactlyInAnyOrder(ImmutableList.of("A", "B"), ImmutableList.of("cancelled", "paid"));
        query.keyword("idLike,statusLike", "");
        assertThat(query.getOrConditions()).isEmpty();
        assertThatThrownBy(() -> new OrderQuery().selectCount("total").groupBy(Order::getStatus)
                .orderByAsc(Order::getCreatedAt).getProjections()).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 用于检验声明式筛选、排序和组合条件的订单查询。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class SearchQuery extends Query<Order> {
        /**
         * 查询中允许命中的标识集合。
         */
        String idIn;
        /**
         * 查询需要排除的状态集合。
         */
        List<String> statusNotIn;
        /**
         * 状态模糊匹配的搜索词。
         */
        String statusLike;
    }

    /**
     * 提供可被具体业务查询继承的公共筛选字段。
     *
     * @param <T> 查询结果对应的聚合类型
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class CommonQuery<T extends AggregateRoot<?>> extends Query<T> {
        /**
         * 从通用查询基类继承的状态筛选条件。
         */
        String status;
    }

    /**
     * 订单查询子类，用于核对继承字段、集合条件和临时字段的处理。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class BusinessQuery extends CommonQuery<Order> {
        /**
         * 查询中允许命中的标识集合。
         */
        List<String> idIn;
        /**
         * 不应生成持久化条件的客户端备注。
         */
        transient String clientNote = "not a filter";
    }

    /**
     * 在测试框架中执行 <code>query.getWhereConditions()</code>，验证该场景。
     */
    @Test
    void nullOperatorsShouldBeRecordedWithoutValue() {
        OrderQuery query = new OrderQuery()
                .isNull(Order::getDeletedAt)
                .isNotNull(Order::getCreatedAt);

        assertThat(query.getWhereConditions())
                .extracting(LambdaCondition::operator)
                .containsExactly("IS_NULL", "IS_NOT_NULL");
    }

    /**
     * 验证<code>query.getWhereConditions()</code>为空。
     */
    @Test
    void valueOperatorShouldIgnoreNullValue() {
        OrderQuery query = new OrderQuery().eq(Order::getStatus, null);

        assertThat(query.getWhereConditions()).isEmpty();
    }

    /**
     * 在测试框架中执行 <code>query.getWhereConditions()</code>、<code>org.assertj.core.groups.Tuple.tuple()</code>，验证该场景。
     */
    @Test
    void richQueryMethodShouldComposeDomainConditions() {
        OrderQuery query = new OrderQuery().paid().createdAfter(LocalDateTime.of(2026, 1, 1, 0, 0));

        assertThat(query.getWhereConditions())
                .extracting(LambdaCondition::property, LambdaCondition::operator, LambdaCondition::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("status", "=", "PAID"),
                        org.assertj.core.groups.Tuple.tuple("createdAt", ">=", LocalDateTime.of(2026, 1, 1, 0, 0))
                );
    }

    /**
     * 验证<code>condition.propertyRef().space()</code> 等于 <code>PropertySpace.PERSISTENCE</code>，<code>condition.property()</code> 等于 <code>"createdAt"</code>，<code>query.getSize()</code> 等于 <code>20</code>。
     */
    @Test
    void persistenceScopeShouldKeepPoPropertySeparateFromDomainModel() {
        OrderQuery query = new OrderQuery();

        query.withPO(OrderPO.class)
                .eq(OrderPO::getOrderStatus, "PAID")
                .isNull(OrderPO::getDeletedAt)
                .orderByDesc(OrderPO::getCreatedAt)
                .current(2)
                .size(20);

        assertThat(query.getWhereConditions())
                .extracting(condition -> condition.propertyRef().space(),
                        LambdaCondition::property,
                        condition -> condition.propertyRef().ownerType())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(PropertySpace.PERSISTENCE, "orderStatus", OrderPO.class),
                        org.assertj.core.groups.Tuple.tuple(PropertySpace.PERSISTENCE, "deletedAt", OrderPO.class));
        assertThat(query.getOrderByConditions()).singleElement().satisfies(condition -> {
            assertThat(condition.propertyRef().space()).isEqualTo(PropertySpace.PERSISTENCE);
            assertThat(condition.property()).isEqualTo("createdAt");
        });
        assertThat(query.getCurrent()).isEqualTo(2);
        assertThat(query.getSize()).isEqualTo(20);
    }

    /**
     * 订单测试查询对象，供构造仓储检索条件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderQuery extends Query<Order> {

        /**
         * 通过 <code>eq()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>eq(Order::getStatus, "PAID")</code>
         */
        OrderQuery paid() {
            return eq(Order::getStatus, "PAID");
        }

        /**
         * 通过 <code>ge()</code> 取得当前测试需要的结果。
         *
         * @param time 传给 <code>ge()</code> 的 <code>LocalDateTime</code> 输入
         * @return 当前测试使用的结果，取自 <code>ge(Order::getCreatedAt, time)</code>
         */
        OrderQuery createdAfter(LocalDateTime time) {
            return ge(Order::getCreatedAt, time);
        }
    }

    /**
     * 供测试验证事件应用和持久化的聚合样本。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Order extends AggregateRoot<String> {

        /**
         * 标识当前测试对象的主键或事件标识。
         */
        private final String id;
        /**
         * 测试替身返回、模拟或捕获的状态。
         */
        private final String status;
        /**
         * 记录创建的时间。
         */
        private final LocalDateTime createdAt;
        /**
         * 记录被逻辑删除的时间。
         */
        private final LocalDateTime deletedAt;

        /**
         * 用给定值初始化 <code>Order</code> 实例。
         *
         * @param id        <code>id</code> 字段
         * @param status    <code>status</code> 字段
         * @param createdAt 记录创建的时间
         * @param deletedAt 记录被逻辑删除的时间
         */
        Order(String id, String status, LocalDateTime createdAt, LocalDateTime deletedAt) {
            this.id = id;
            this.status = status;
            this.createdAt = createdAt;
            this.deletedAt = deletedAt;
        }

        /**
         * 读取<code>id</code> 字段。
         *
         * @return <code>id</code> 字段
         */
        @Override
        public String id() {
            return id;
        }

        /**
         * 读取<code>status</code> 字段。
         *
         * @return <code>status</code> 字段
         */
        String getStatus() {
            return status;
        }

        /**
         * 读取记录创建的时间。
         *
         * @return 记录创建的时间
         */
        LocalDateTime getCreatedAt() {
            return createdAt;
        }

        /**
         * 读取记录被逻辑删除的时间。
         *
         * @return 记录被逻辑删除的时间
         */
        LocalDateTime getDeletedAt() {
            return deletedAt;
        }
    }

    /**
     * 持久化层使用的订单测试数据模型。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderPO {

        /**
         * 商品或订单合同要求检查的订单状态。
         */
        private String orderStatus;
        /**
         * 记录创建的时间。
         */
        private LocalDateTime createdAt;
        /**
         * 记录被逻辑删除的时间。
         */
        private LocalDateTime deletedAt;

        /**
         * 读取<code>orderStatus</code> 字段。
         *
         * @return <code>orderStatus</code> 字段
         */
        String getOrderStatus() {
            return orderStatus;
        }

        /**
         * 读取记录创建的时间。
         *
         * @return 记录创建的时间
         */
        LocalDateTime getCreatedAt() {
            return createdAt;
        }

        /**
         * 读取记录被逻辑删除的时间。
         *
         * @return 记录被逻辑删除的时间
         */
        LocalDateTime getDeletedAt() {
            return deletedAt;
        }
    }
}
