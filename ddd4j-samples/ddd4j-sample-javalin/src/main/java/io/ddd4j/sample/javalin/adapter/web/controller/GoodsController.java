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
package io.ddd4j.sample.javalin.adapter.web.controller;

import io.ddd4j.core.api.R;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.adapter.http.goods.GoodsResponse;
import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.domain.goods.model.GoodsId;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.javalin.apibuilder.EndpointGroup;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.stream.Collectors;

import static io.javalin.apibuilder.ApiBuilder.*;

/**
 * 商品 REST 控制器（第三轨：Model/Query 快速 CRUD 模式）。
 *
 * <p>通过 {@link EndpointGroup} 暴露路由注册入口，调用方在 Javalin 启动时通过
 * {@code app.routes(goodsController::routes)} 注册。
 * 响应统一使用 ddd4j 的 {@link R}{@code <T>} 包装。
 *
 * <h2>路由列表</h2>
 * <table border="1">
 *   <caption>商品 REST 路由</caption>
 *   <tr><th>HTTP</th><th>路径</th><th>用途</th></tr>
 *   <tr><td>POST</td><td>/api/goods</td><td>创建商品</td></tr>
 *   <tr><td>PUT</td><td>/api/goods/{id}</td><td>更新商品</td></tr>
 *   <tr><td>PUT</td><td>/api/goods/{id}/status</td><td>调整商品状态</td></tr>
 *   <tr><td>DELETE</td><td>/api/goods/{id}</td><td>软删除商品</td></tr>
 *   <tr><td>GET</td><td>/api/goods/{id}</td><td>按 ID 查询</td></tr>
 *   <tr><td>GET</td><td>/api/goods/by-code</td><td>按编码查询</td></tr>
 *   <tr><td>GET</td><td>/api/goods/page</td><td>充血分页查询</td></tr>
 *   <tr><td>GET</td><td>/api/goods/list</td><td>充血列表查询</td></tr>
 *   <tr><td>GET</td><td>/api/goods/count</td><td>充血计数</td></tr>
 * </table>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GoodsController {

    /**
     * 处理商品创建、维护和查询操作的应用服务。
     */
    private final GoodsApplicationService applicationService;

    /**
     * 绑定处理商品请求的应用服务。
     *
     * @param applicationService 商品应用服务
     */
    public GoodsController(GoodsApplicationService applicationService) {
        this.applicationService = Objects.requireNonNull(applicationService, "applicationService must not be null");
    }

    /**
     * 从 Javalin Context 手动绑定 {@link GoodsSpuQuery}（Javalin 4.x 不支持自动绑定 query 字段到 JavaBean）。
     *
     * @param ctx 提供查询参数的当前请求
     * @return 根据当前请求参数绑定的商品查询
     */
    private static GoodsSpuQuery bindQuery(Context ctx) {
        GoodsSpuQuery query = new GoodsSpuQuery();
        if (Objects.nonNull(ctx.queryParam("code"))) {
            query.setSpuCode(ctx.queryParam("code"));
        }
        if (Objects.nonNull(ctx.queryParam("nameLike"))) {
            query.setNameLike(ctx.queryParam("nameLike"));
        }
        try {
            if (Objects.nonNull(ctx.queryParam("status"))) {
                query.setStatus(GoodsStatus.valueOf(ctx.queryParam("status")));
            }
            if (Objects.nonNull(ctx.queryParam("priceMin"))) {
                query.setPriceMin(new BigDecimal(ctx.queryParam("priceMin")));
            }
            if (Objects.nonNull(ctx.queryParam("priceMax"))) {
                query.setPriceMax(new BigDecimal(ctx.queryParam("priceMax")));
            }
        } catch (IllegalArgumentException invalidFilter) {
            throw new BadRequestResponse("invalid goods status or price filter");
        }
        if (Objects.nonNull(ctx.queryParam("current"))) {
            query.setCurrent(ctx.queryParamAsClass("current", Long.class).get());
        }
        if (Objects.nonNull(ctx.queryParam("size"))) {
            query.setSize(ctx.queryParamAsClass("size", Long.class).get());
        }
        return query.setOrderBys(ctx.queryParam("orderBys"));
    }

    /**
     * 以 {@link EndpointGroup} 形式暴露本控制器的全部路由。
     */
    public void routes() {
        // POST /api/goods —— 创建商品
        post("/api/goods", ctx -> {
            CreateGoodsRequest req = ctx.bodyAsClass(CreateGoodsRequest.class);
            GoodsSpu goods = applicationService.create(
                    req.code(), req.name(), req.price(), req.stock());
            ctx.status(201).json(R.ok(GoodsResponse.from(goods)));
        });

        // PUT /api/goods/{id} —— 更新商品
        put("/api/goods/{id}", ctx -> {
            Long id = ctx.pathParamAsClass("id", Long.class).get();
            UpdateGoodsRequest req = ctx.bodyAsClass(UpdateGoodsRequest.class);
            GoodsSpu goods = applicationService.update(
                    GoodsId.of(id), req.name(), req.price());
            ctx.json(R.ok(GoodsResponse.from(goods)));
        });

        // PUT /api/goods/{id}/status —— 调整商品状态
        put("/api/goods/{id}/status", ctx -> {
            Long id = ctx.pathParamAsClass("id", Long.class).get();
            String rawStatus = ctx.queryParamAsClass("status", String.class).get();
            GoodsStatus status;
            try {
                status = GoodsStatus.valueOf(rawStatus);
            } catch (IllegalArgumentException invalidStatus) {
                throw new BadRequestResponse("invalid goods status");
            }
            GoodsSpu goods = applicationService.changeStatus(GoodsId.of(id), status);
            ctx.json(R.ok(GoodsResponse.from(goods)));
        });

        // DELETE /api/goods/{id} —— 软删除
        delete("/api/goods/{id}", ctx -> {
            Long id = ctx.pathParamAsClass("id", Long.class).get();
            applicationService.delete(GoodsId.of(id));
            ctx.json(R.ok());
        });

        // 固定查询路径先于 /api/goods/{id} 注册，避免被当作商品 ID。
        // GET /api/goods/by-code?code=xxx —— 按编码查询
        get("/api/goods/by-code", ctx -> {
            String code = ctx.queryParamAsClass("code", String.class)
                    .check(StrKit::isNotBlank, "goods code must not be blank").get();
            GoodsSpu goods;
            try {
                goods = applicationService.getByCode(code);
            } catch (BizRuntimeException missingGoods) {
                throw new BadRequestResponse("goods code not found");
            }
            ctx.json(R.ok(GoodsResponse.from(goods)));
        });

        // GET /api/goods/page —— 充血分页查询
        // Javalin 不会自动绑定 query 字段到 JavaBean，需要手动把 queryParam 拷到 GoodsSpuQuery
        get("/api/goods/page", ctx -> {
            GoodsSpuQuery query = bindQuery(ctx);
            ctx.json(R.ok(applicationService.pageQuery(query).convert(GoodsResponse::from)));
        });

        // GET /api/goods/list —— 充血列表查询
        get("/api/goods/list", ctx -> {
            GoodsSpuQuery query = bindQuery(ctx);
            ctx.json(R.ok(applicationService.listQuery(query).stream().map(GoodsResponse::from).collect(Collectors.toList())));
        });

        // GET /api/goods/count —— 充血计数
        get("/api/goods/count", ctx -> {
            GoodsSpuQuery query = bindQuery(ctx);
            ctx.json(R.ok(applicationService.countQuery(query)));
        });

        // GET /api/goods/{id} —— 按 ID 查询
        get("/api/goods/{id}", ctx -> {
            Long id = ctx.pathParamAsClass("id", Long.class).get();
            ctx.json(R.ok(GoodsResponse.from(applicationService.getById(GoodsId.of(id)))));
        });
    }

    // ========================= 请求 DTO =========================

    /**
     * 沿用普通 Javalin 演示的请求显示格式，字段、JSON 访问器和值相等规则由共享请求定义。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     */
    public static class CreateGoodsRequest extends io.ddd4j.sample.adapter.http.goods.CreateGoodsRequest {

        /**
         * 供请求反序列化时逐个绑定字段。
         */
        public CreateGoodsRequest() {
        }

        /**
         * 建立创建商品请求。
         *
         * @param code  商品编码
         * @param name  商品名称
         * @param price 单价
         * @param stock 初始库存
         */
        public CreateGoodsRequest(String code, String name, BigDecimal price, Integer stock) {
            super(code, name, price, stock);
        }

        @Override
        public String toString() {
            return "GoodsController.CreateGoodsRequest(code=" + getCode() + ", name=" + getName()
                    + ", price=" + getPrice() + ", stock=" + getStock() + ")";
        }
    }

    /**
     * 使用普通 Javalin 演示的更新请求显示格式。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     */
    public static class UpdateGoodsRequest extends io.ddd4j.sample.adapter.http.goods.UpdateGoodsRequest {

        /**
         * 供请求反序列化时逐个绑定字段。
         */
        public UpdateGoodsRequest() {
        }

        /**
         * 建立修改商品请求。
         *
         * @param name  商品名称
         * @param price 单价
         */
        public UpdateGoodsRequest(String name, BigDecimal price) {
            super(name, price);
        }

        @Override
        public String toString() {
            return "GoodsController.UpdateGoodsRequest(name=" + getName() + ", price=" + getPrice() + ")";
        }
    }
}
