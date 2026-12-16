package io.ddd4j.sample.dropwizard.adapter.web.resource;

import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.jaxrs.CatalogResource;
import jakarta.ws.rs.Path;

/**
 * Dropwizard 商品交易 HTTP 入口，转发商品和订单请求到共用的交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Path("/api")
public class CatalogTradeResource extends CatalogResource {
    /**
     * 将传入的商品交易操作绑定到 HTTP 入口。
     *
     * @param api 共用的商品交易 HTTP 操作
     */
    public CatalogTradeResource(CatalogApi api) {
        super(api);
    }
}
