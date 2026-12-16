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
package io.ddd4j.sample.javalin.satoken.adapter.web.route;

import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.adapter.http.javalin.JavalinCatalogRoutes;


/**
 * 绑定已由宿主鉴权的商品交易前缀。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogTradeRoutes {

    private CatalogTradeRoutes() {
    }

    /**
     * 在当前宿主注册需要鉴权的交易路径。
     *
     * @param catalog 宿主装配的交易入口
     */
    public static void register(CatalogEndpoints catalog) {
        JavalinCatalogRoutes.register("/orders/catalog", catalog);
    }
}
