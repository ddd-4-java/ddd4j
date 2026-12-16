package io.ddd4j.sample.adapter.http.vertx;

import io.ddd4j.sample.adapter.http.endpoint.ReactiveCatalogEndpoints;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import reactor.core.publisher.Mono;

import java.util.function.BiConsumer;

/**
 * 两种鉴权入口复用的交易路由。宿主提供访问路径和请求作用域。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class VertxCatalogRoutes {

    private VertxCatalogRoutes() {
    }

    /**
     * 宿主统一处理认证、授权和在途请求生命周期。
     *
     * @param prefix  宿主暴露的路径前缀
     * @param router  当前应用的路由
     * @param execute 宿主提供的受保护执行入口
     */
    public static void register(String prefix, Router router, BiConsumer<RoutingContext, String> execute) {
        router.get(prefix + "/goods").handler(ctx -> execute.accept(ctx, "catalog-pageGoods"));
        router.get(prefix + "/orders").handler(ctx -> execute.accept(ctx, "catalog-pageOrders"));
        router.post(prefix + "/goods/query/batch").handler(ctx -> execute.accept(ctx, "catalog-batchGoods"));
        router.put(prefix + "/goods/:code").handler(ctx -> execute.accept(ctx, "catalog-rename"));
        router.put(prefix + "/goods/:code/sale").handler(ctx -> execute.accept(ctx, "catalog-changeSale"));
        router.post(prefix + "/goods/:code/skus").handler(ctx -> execute.accept(ctx, "catalog-addSkus"));
        router.put(prefix + "/goods/:code/skus/prices").handler(ctx -> execute.accept(ctx, "catalog-changePrices"));
        router.delete(prefix + "/goods/:code/skus/:skuCode").handler(ctx -> execute.accept(ctx, "catalog-removeSku"));
        router.delete(prefix + "/goods/:code").handler(ctx -> execute.accept(ctx, "catalog-deleteGoods"));
        router.post(prefix + "/goods/:code").handler(ctx -> execute.accept(ctx, "catalog-createGoods"));
        router.get(prefix + "/goods/:code").handler(ctx -> execute.accept(ctx, "catalog-goods"));
        router.post(prefix + "/orders/:code").handler(ctx -> execute.accept(ctx, "catalog-placeOrder"));
        router.post(prefix + "/orders/:code/payment").handler(ctx -> execute.accept(ctx, "catalog-confirmPayment"));
        router.post(prefix + "/orders/:code/cancel").handler(ctx -> execute.accept(ctx, "catalog-cancelOrder"));
        router.post(prefix + "/orders/:code/fulfill").handler(ctx -> execute.accept(ctx, "catalog-fulfillOrder"));
        router.get(prefix + "/orders/:code").handler(ctx -> execute.accept(ctx, "catalog-order"));
    }

    /**
     * 认证完成后解析请求参数，交给响应式交易入口。
     *
     * @param catalog   当前应用的交易入口
     * @param ctx       当前请求
     * @param operation 已完成授权的路由操作
     * @return 尚未订阅的交易响应
     */
    public static Mono<Reply> dispatch(ReactiveCatalogEndpoints catalog, RoutingContext ctx, String operation) {
        String tenant = ctx.request().getHeader("X-Tenant-Id");
        String code = ctx.pathParam("code");
        switch (operation) {
            case "catalog-pageGoods":
                return catalog.pageGoods(tenant, ctx.request().getParam("name"), ctx.request().getParam("page"), ctx.request().getParam("size"));
            case "catalog-pageOrders":
                return catalog.pageOrders(tenant, ctx.request().getParam("state"), ctx.request().getParam("page"), ctx.request().getParam("size"));
            case "catalog-batchGoods":
                return catalog.batchGoods(tenant, ctx.body().asString());
            case "catalog-rename":
                return catalog.rename(tenant, code, ctx.body().asString());
            case "catalog-changeSale":
                return catalog.changeSale(tenant, code, ctx.body().asString());
            case "catalog-addSkus":
                return catalog.addSkus(tenant, code, ctx.body().asString());
            case "catalog-changePrices":
                return catalog.changePrices(tenant, code, ctx.body().asString());
            case "catalog-removeSku":
                return catalog.removeSku(tenant, code, ctx.pathParam("skuCode"));
            case "catalog-deleteGoods":
                return catalog.deleteGoods(tenant, code);
            case "catalog-createGoods":
                return catalog.createGoods(tenant, code, ctx.body().asString());
            case "catalog-goods":
                return catalog.goods(tenant, code);
            case "catalog-confirmPayment":
                return catalog.confirmPayment(ctx.request().getHeader("Idempotency-Key"), tenant, code, ctx.body().asString());
            case "catalog-cancelOrder":
                return catalog.cancelOrder(tenant, code);
            case "catalog-fulfillOrder":
                return catalog.fulfillOrder(tenant, code);
            case "catalog-placeOrder":
                return catalog.placeOrder(tenant, code, ctx.body().asString());
            case "catalog-order":
                return catalog.order(tenant, code);
            default:
                throw new IllegalArgumentException(operation);
        }
    }
}
