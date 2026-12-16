package io.ddd4j.sample.quarkus.adapter.web.resource;

import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.jaxrs.CatalogResource;
import javax.inject.Inject;
import javax.ws.rs.Path;
import javax.ws.rs.core.Context;

/**
 * Quarkus 商品交易 HTTP 入口，转发商品和订单请求到共用的交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@io.quarkus.runtime.Startup
@javax.inject.Singleton
@io.quarkus.arc.properties.IfBuildProperty(name = "sample.goods.standalone", stringValue = "false", enableIfMissing = true)
@Path("/api")
public class CatalogTradeResource extends CatalogResource {
    /**
     * 注入已由宿主装配的交易入口。
     *
     * @param catalog 商品与订单操作
     */
    @Inject
    public CatalogTradeResource(@Context CatalogApi catalog) {
        super(catalog);
    }
}
