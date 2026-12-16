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
package io.ddd4j.sample.adapter.http.javalin.goods;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.R;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.adapter.http.goods.GoodsResponse;
import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.javalin.apibuilder.EndpointGroup;

import javax.inject.Inject;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import static io.javalin.apibuilder.ApiBuilder.get;

/**
 * 商品充血查询资源（Javalin 适配，读侧）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GoodsQueryResource {

    /**
     * 处理商品创建、维护和查询操作的应用服务。
     */
    private final GoodsApplicationService applicationService;

    /**
     * 创建商品查询资源。
     *
     * @param applicationService 商品应用服务
     */
    @Inject
    public GoodsQueryResource(GoodsApplicationService applicationService) {
        this.applicationService = Objects.requireNonNull(applicationService, "applicationService must not be null");
    }

    /**
     * 构建商品 HTTP 路由。
     *
     * @return 商品路由组
     */
    public EndpointGroup routes() {
        return () -> {
            // GET /api/goods/page
            get("/api/goods/page", ctx -> {
                GoodsSpuQuery query = buildQuery(ctx);
                if (Objects.nonNull(ctx.queryParam("current"))) {
                    query.setCurrent(Long.parseLong(ctx.queryParam("current")));
                }
                if (Objects.nonNull(ctx.queryParam("size"))) {
                    query.setSize(Long.parseLong(ctx.queryParam("size")));
                }
                ctx.json(R.ok(applicationService.pageQuery(query).convert(GoodsResponse::from)));
            });

            // GET /api/goods/list
            get("/api/goods/list", ctx -> {
                GoodsSpuQuery query = buildQuery(ctx);
                List<GoodsSpu> list = applicationService.listQuery(query);
                ctx.json(R.ok(list.stream().map(GoodsResponse::from).collect(ImmutableList.toImmutableList())));
            });

            // GET /api/goods/count
            get("/api/goods/count", ctx -> {
                GoodsSpuQuery query = buildQuery(ctx);
                ctx.json(R.ok(applicationService.countQuery(query)));
            });
        };
    }

    /**
     * 将分页和筛选请求属性绑定到领域商品查询。
     *
     * @param ctx 当前 Web 框架的请求上下文
     * @return 可由仓储执行的商品查询
     */
    private GoodsSpuQuery buildQuery(io.javalin.http.Context ctx) {
        GoodsSpuQuery query = new GoodsSpuQuery();
        query.setSpuCode(ctx.queryParam("code"));
        query.setNameLike(ctx.queryParam("nameLike"));
        String status = ctx.queryParam("status");
        if (Objects.nonNull(status) && StrKit.isNotBlank(status)) {
            query.setStatus(GoodsStatus.valueOf(status.toUpperCase()));
        }
        String priceMin = ctx.queryParam("priceMin");
        if (Objects.nonNull(priceMin) && StrKit.isNotBlank(priceMin)) {
            query.setPriceMin(new BigDecimal(priceMin));
        }
        String priceMax = ctx.queryParam("priceMax");
        if (Objects.nonNull(priceMax) && StrKit.isNotBlank(priceMax)) {
            query.setPriceMax(new BigDecimal(priceMax));
        }
        query.setOrderBys(ctx.queryParam("orderBys"));
        return query;
    }
}
