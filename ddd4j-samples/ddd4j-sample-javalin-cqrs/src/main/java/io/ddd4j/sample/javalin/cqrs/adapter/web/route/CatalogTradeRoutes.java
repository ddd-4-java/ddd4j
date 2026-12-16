package io.ddd4j.sample.javalin.cqrs.adapter.web.route;

import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.adapter.http.javalin.JavalinCatalogRoutes;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.javalin.apibuilder.ApiBuilder;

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
     * 注册接入 CQRS 命令和投影的商品交易路由。
     *
     * @param catalog 当前商品交易入口
     */
    public static void register(CatalogCqrs catalog) {
        JavalinCatalogRoutes.register("/orders/catalog", catalog);
        ApiBuilder.post("/orders/catalog/projections/orders/{code}", ctx -> {
            Reply reply = catalog.project(ctx.header("X-Tenant-Id"), ctx.pathParam("code"));
            ctx.status(reply.getStatus()).contentType("application/json").result(reply.getBody());
        });
    }
}
