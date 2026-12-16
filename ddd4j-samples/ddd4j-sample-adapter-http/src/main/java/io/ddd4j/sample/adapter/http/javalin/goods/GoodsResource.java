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

import io.ddd4j.core.api.R;
import io.ddd4j.sample.adapter.http.goods.CreateGoodsRequest;
import io.ddd4j.sample.adapter.http.goods.GoodsResponse;
import io.ddd4j.sample.adapter.http.goods.UpdateGoodsRequest;
import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.domain.goods.model.GoodsId;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import io.javalin.apibuilder.EndpointGroup;
import jakarta.inject.Inject;

import java.util.Objects;

import static io.javalin.apibuilder.ApiBuilder.*;

/**
 * 商品 REST 资源（Javalin 适配，写侧）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GoodsResource {

    /**
     * 处理商品创建、维护和查询操作的应用服务。
     */
    private final GoodsApplicationService applicationService;

    /**
     * 创建商品写入资源。
     *
     * @param applicationService 商品应用服务
     */
    @Inject
    public GoodsResource(GoodsApplicationService applicationService) {
        this.applicationService = Objects.requireNonNull(applicationService, "applicationService must not be null");
    }

    /**
     * 构建商品 HTTP 路由。
     *
     * @return 商品路由组
     */
    public EndpointGroup routes() {
        return () -> {
            // POST /api/goods —— 创建商品
            post("/api/goods", ctx -> {
                CreateGoodsRequest req = ctx.bodyAsClass(CreateGoodsRequest.class);
                GoodsSpu goods = applicationService.create(
                        req.code(), req.name(), req.price(), req.stock());
                ctx.status(201).json(R.ok(GoodsResponse.from(goods)));
            });

            // PUT /api/goods/{id} —— 更新商品
            put("/api/goods/{id}", ctx -> {
                Long id = Long.parseLong(ctx.pathParam("id"));
                UpdateGoodsRequest req = ctx.bodyAsClass(UpdateGoodsRequest.class);
                GoodsSpu goods = applicationService.update(
                        GoodsId.of(id), req.name(), req.price());
                ctx.json(R.ok(GoodsResponse.from(goods)));
            });

            // PUT /api/goods/{id}/status?status=xxx —— 调整状态
            put("/api/goods/{id}/status", ctx -> {
                Long id = Long.parseLong(ctx.pathParam("id"));
                GoodsStatus status = GoodsStatus.valueOf(ctx.queryParam("status").toUpperCase());
                GoodsSpu goods = applicationService.changeStatus(GoodsId.of(id), status);
                ctx.json(R.ok(GoodsResponse.from(goods)));
            });

            // DELETE /api/goods/{id} —— 软删
            delete("/api/goods/{id}", ctx -> {
                Long id = Long.parseLong(ctx.pathParam("id"));
                applicationService.delete(GoodsId.of(id));
                ctx.json(R.ok());
            });

            // GET /api/goods/by-code?code=xxx —— 按编码查询
            get("/api/goods/by-code", ctx -> {
                String code = ctx.queryParam("code");
                ctx.json(R.ok(GoodsResponse.from(applicationService.getByCode(code))));
            });

            // GET /api/goods/{id} —— 按 ID 查询
            get("/api/goods/{id}", ctx -> {
                Long id = Long.parseLong(ctx.pathParam("id"));
                ctx.json(R.ok(GoodsResponse.from(applicationService.getById(GoodsId.of(id)))));
            });
        };
    }
}
