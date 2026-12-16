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
package io.ddd4j.sample.javalin.satoken.goods.domain;

import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 商品排序解析在三线上的共同契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class GoodsQueryContractTest {

    /**
     * 核对<code>condition.property()</code> 等于 <code>property</code>，<code>condition.getOperator()</code> 等于 <code>direction</code>。
     *
     * @param condition 决定本次测试操作或断言是否成立的条件
     * @param property  传给 <code>assertEquals()</code> 的 <code>String</code> 输入
     * @param direction 传给 <code>assertEquals()</code> 的 <code>String</code> 输入
     */
    private static void assertOrder(LambdaCondition condition, String property, String direction) {
        assertEquals(property, condition.property());
        assertEquals(direction, condition.getOperator());
    }

    /**
     * 验证<code>query.setOrderBys( "id_ASC,createTime_DESC,updateTime_ASC,price_DESC,unknown_ASC,invalid")</code> 与…为同一实例 <code>query</code>，<code>orders.size()</code> 等于 <code>4</code>。
     */
    @Test
    void supportsAllWhitelistedSortPropertiesAndIgnoresInvalidClauses() {
        GoodsSpuQuery query = new GoodsSpuQuery();

        assertSame(query, query.setOrderBys(
                "id_ASC,createTime_DESC,updateTime_ASC,price_DESC,unknown_ASC,invalid"));

        List<LambdaCondition> orders = query.getOrderByConditions();
        assertEquals(4, orders.size());
        assertOrder(orders.get(0), "id", "ASC");
        assertOrder(orders.get(1), "createTime", "DESC");
        assertOrder(orders.get(2), "updateTime", "ASC");
        assertOrder(orders.get(3), "price", "DESC");
    }

    /**
     * 验证<code>query.setOrderBys(" ")</code> 与…为同一实例 <code>query</code>，<code>query.getOrderByConditions().size()</code> 等于 <code>0</code>。
     */
    @Test
    void blankSortExpressionDoesNotAddConditions() {
        GoodsSpuQuery query = new GoodsSpuQuery();

        assertSame(query, query.setOrderBys("  "));
        assertEquals(0, query.getOrderByConditions().size());
    }
}
