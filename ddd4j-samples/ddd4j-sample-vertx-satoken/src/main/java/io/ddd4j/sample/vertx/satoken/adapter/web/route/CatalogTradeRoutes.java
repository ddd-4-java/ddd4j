package io.ddd4j.sample.vertx.satoken.adapter.web.route;

import io.ddd4j.sample.adapter.http.vertx.VertxCatalogRoutes;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;

import java.util.function.BiConsumer;

/**
 * 将交易路由交给宿主执行器，保留异步请求与认证上下文。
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
     * @param router  宿主路由器
     * @param execute 保留异步请求上下文的执行器
     */
    public static void register(Router router, BiConsumer<RoutingContext, String> execute) {
        VertxCatalogRoutes.register("/orders/catalog", router, execute);
    }
}
