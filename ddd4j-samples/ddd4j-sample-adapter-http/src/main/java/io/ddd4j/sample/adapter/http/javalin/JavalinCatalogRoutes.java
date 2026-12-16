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
package io.ddd4j.sample.adapter.http.javalin;

import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.javalin.apibuilder.ApiBuilder;
import io.javalin.http.Context;

/**
 * 四种 Javalin 入口复用的交易路由。宿主选择路径前缀，负责认证和请求作用域。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class JavalinCatalogRoutes {

    private static final String TENANT_HEADER = "X-Tenant-Id";
    private static final String BATCH_QUERY = "/goods/query/batch";

    private JavalinCatalogRoutes() {
    }

    /**
     * 区分只读操作和写操作。批量查询用请求体传商品编码，按匹配模板精确识别。
     *
     * @param prefix 宿主暴露的路径前缀
     * @param path   Javalin 匹配的路由模板
     * @param method HTTP 方法
     * @return 当前请求是否属于交易查询
     */
    public static boolean isRead(String prefix, String path, String method) {
        return ("GET".equals(method) && path.startsWith(prefix + "/"))
                || ("POST".equals(method) && (prefix + BATCH_QUERY).equals(path));
    }

    /**
     * 从当前 HTTP 请求提取租户、查询条件与支付幂等键，并原样转发交易结果。
     *
     * @param prefix  宿主暴露的路径前缀
     * @param catalog 已装配的商品与订单操作
     */
    public static void register(String prefix, CatalogEndpoints catalog) {
        ApiBuilder.get(prefix + "/goods", ctx -> respond(ctx, catalog.pageGoods(
                ctx.header(TENANT_HEADER), ctx.queryParam("name"), ctx.queryParam("page"), ctx.queryParam("size"))));
        ApiBuilder.post(prefix + BATCH_QUERY, ctx -> respond(ctx, catalog.batchGoods(
                ctx.header(TENANT_HEADER), ctx.body())));
        ApiBuilder.post(prefix + "/goods/{code}", ctx -> respond(ctx, catalog.createGoods(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"), ctx.body())));
        ApiBuilder.get(prefix + "/goods/{code}", ctx -> respond(ctx, catalog.goods(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"))));
        ApiBuilder.put(prefix + "/goods/{code}", ctx -> respond(ctx, catalog.rename(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"), ctx.body())));
        ApiBuilder.put(prefix + "/goods/{code}/sale", ctx -> respond(ctx, catalog.changeSale(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"), ctx.body())));
        ApiBuilder.post(prefix + "/goods/{code}/skus", ctx -> respond(ctx, catalog.addSkus(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"), ctx.body())));
        ApiBuilder.put(prefix + "/goods/{code}/skus/prices", ctx -> respond(ctx, catalog.changePrices(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"), ctx.body())));
        ApiBuilder.delete(prefix + "/goods/{code}/skus/{skuCode}", ctx -> respond(ctx, catalog.removeSku(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"), ctx.pathParam("skuCode"))));
        ApiBuilder.delete(prefix + "/goods/{code}", ctx -> respond(ctx, catalog.deleteGoods(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"))));

        ApiBuilder.get(prefix + "/orders", ctx -> respond(ctx, catalog.pageOrders(
                ctx.header(TENANT_HEADER), ctx.queryParam("state"), ctx.queryParam("page"), ctx.queryParam("size"))));
        ApiBuilder.post(prefix + "/orders/{code}", ctx -> respond(ctx, catalog.placeOrder(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"), ctx.body())));
        ApiBuilder.post(prefix + "/orders/{orderNo}/payment", ctx -> respond(ctx, catalog.confirmPayment(
                ctx.header("Idempotency-Key"), ctx.header(TENANT_HEADER), ctx.pathParam("orderNo"), ctx.body())));
        ApiBuilder.post(prefix + "/orders/{orderNo}/cancel", ctx -> respond(ctx, catalog.cancelOrder(
                ctx.header(TENANT_HEADER), ctx.pathParam("orderNo"))));
        ApiBuilder.post(prefix + "/orders/{orderNo}/fulfill", ctx -> respond(ctx, catalog.fulfillOrder(
                ctx.header(TENANT_HEADER), ctx.pathParam("orderNo"))));
        ApiBuilder.get(prefix + "/orders/{code}", ctx -> respond(ctx, catalog.order(
                ctx.header(TENANT_HEADER), ctx.pathParam("code"))));
    }

    /**
     * 将业务状态码和原始 JSON 正文写入当前响应。
     *
     * @param ctx   当前请求上下文
     * @param reply 交易入口返回的 HTTP 结果
     */
    private static void respond(Context ctx, Reply reply) {
        ctx.status(reply.getStatus()).contentType("application/json").result(reply.getBody());
    }
}
