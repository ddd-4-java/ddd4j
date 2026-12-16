package io.ddd4j.sample.javalin.adapter.web.route;

import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.adapter.http.javalin.JavalinCatalogRoutes;

/**
 * 将商品创建、下单和履约等操作注册为 Javalin HTTP 路由。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogTradeRoutes {
    /**
     * 限制调用方直接创建 <code>CatalogTradeRoutes</code> 实例。
     */
    private CatalogTradeRoutes() {
    }

    /**
     * 将共用商品交易用例接入当前 Javalin 路由。
     *
     * @param api 共用的商品交易 HTTP 操作
     */
    public static void register(CatalogEndpoints api) {
        JavalinCatalogRoutes.register("/api", api);
    }
}
