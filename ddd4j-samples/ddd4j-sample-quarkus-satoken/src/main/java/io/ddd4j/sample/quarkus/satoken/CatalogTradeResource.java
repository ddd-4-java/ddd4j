package io.ddd4j.sample.quarkus.satoken;

import io.ddd4j.sample.order.adapter.http.CatalogApi;
import io.ddd4j.sample.order.adapter.http.CatalogResource;
import io.quarkus.runtime.Startup;
import javax.inject.Singleton;
import javax.inject.Inject;
import javax.ws.rs.Path;
import javax.ws.rs.core.Context;

/**
 * Quarkus 商品交易 HTTP 入口，转发商品和订单请求到共用的交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Startup
@Singleton
@Path("/orders/catalog")
public class CatalogTradeResource extends CatalogResource {
    /**
     * 将传入的商品交易操作绑定到 HTTP 入口。
     *
     * @param catalog 已装配的商品交易 HTTP 操作
     */
    @Inject
    public CatalogTradeResource(@Context CatalogApi catalog) {
        super(catalog);
    }
}
