package io.ddd4j.sample.vertx.cqrs.adapter.web.route;

import io.ddd4j.sample.adapter.http.endpoint.ReactiveCatalogApi;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.ddd4j.sample.adapter.http.vertx.VertxCatalogRoutes;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import reactor.core.publisher.Mono;

import java.util.function.Supplier;

/**
 * 将商品和订单路由绑定到宿主传入的交易入口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogTradeRoutes {

    private CatalogTradeRoutes() {
    }

    /**
     * 在已安装请求体处理器的路由上注册交易与投影接口。
     *
     * @param router  当前应用的路由
     * @param catalog 响应式交易入口
     */
    public static void register(Router router, ReactiveCatalogApi catalog) {
        VertxCatalogRoutes.register("/orders/catalog", router, (ctx, operation) ->
                catalogRequest(ctx, () -> VertxCatalogRoutes.dispatch(catalog, ctx, operation)));
        router.post("/orders/catalog/projections/orders/:code").handler(ctx -> catalogRequest(ctx, () ->
                catalog.project(ctx.request().getHeader("X-Tenant-Id"), ctx.pathParam("code"))));
    }

    /**
     * 把商品交易任务交给当前 Vert.x 请求的工作执行路径。
     *
     * @param context 当前 Vert.x 路由上下文
     * @param work    响应式交易操作
     */
    private static void catalogRequest(RoutingContext context, Supplier<Mono<Reply>> work) {
        Future.fromCompletionStage(work.get().toFuture(), Vertx.currentContext()).onSuccess(reply -> context.response()
                        .setStatusCode(reply.getStatus()).putHeader("Content-Type", "application/json").end(reply.getBody()))
                .onFailure(context::fail);
    }
}
