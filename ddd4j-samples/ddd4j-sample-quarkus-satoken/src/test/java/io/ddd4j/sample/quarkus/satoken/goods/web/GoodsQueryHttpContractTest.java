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
package io.ddd4j.sample.quarkus.satoken.goods.web;

import io.ddd4j.sample.quarkus.satoken.GoodsStandaloneProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

/**
 * 商品查询 HTTP 路由在三条平台线的共同契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@QuarkusTest
@io.quarkus.test.junit.TestProfile(GoodsQueryHttpContractTest.EmptyCatalogProfile.class)
class GoodsQueryHttpContractTest {

    /** 独立启动空仓储，避免其他商品测试的进程内数据影响未过滤的查询。 */
    public static class EmptyCatalogProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return new GoodsStandaloneProfile().getConfigOverrides();
        }
    }

    /**
     * 请求 <code>GET /api/goods/count</code>，确认 HTTP 响应状态为 200，响应中的 <code>data</code> 等于 <code>0</code>。
     */
    @Test
    void emptyCatalogHasZeroCount() {
        given().when().get("/api/goods/count")
                .then().statusCode(200).body("data", equalTo(0));
    }

    /**
     * 请求 <code>GET /api/goods/list</code>，确认 HTTP 响应状态为 200。
     */
    @Test
    void emptyCatalogHasEmptyList() {
        given().when().get("/api/goods/list")
                .then().statusCode(200).body("data", hasSize(0));
    }
}
