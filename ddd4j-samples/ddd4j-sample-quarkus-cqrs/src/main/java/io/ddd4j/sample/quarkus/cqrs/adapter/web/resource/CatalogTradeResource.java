package io.ddd4j.sample.quarkus.cqrs.adapter.web.resource;

import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.adapter.http.jaxrs.CatalogCqrsResource;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Path;

/**
 * Quarkus 商品交易 HTTP 入口，接入示例的命令总线及订单投影。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@io.quarkus.runtime.Startup
@Singleton
@Path("/orders/catalog")
public class CatalogTradeResource extends CatalogCqrsResource {
    /**
     * 注入已由宿主装配的交易入口。
     *
     * @param catalog 商品与订单操作
     */
    @Inject
    public CatalogTradeResource(CatalogCqrs catalog) {
        super(catalog);
    }
}
