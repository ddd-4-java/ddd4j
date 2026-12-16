package io.ddd4j.sample.helidon.adapter.web.resource;

import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.adapter.http.jaxrs.CatalogResource;
import jakarta.ws.rs.Path;

/**
 * Helidon 商品交易 HTTP 入口，转发商品和订单请求到共用的交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Path("/api")
public class CatalogTradeResource extends CatalogResource {
    /**
     * 将传入的商品交易操作绑定到 HTTP 入口。
     *
     * @param catalog 已装配的商品交易 HTTP 操作
     */
    public CatalogTradeResource(CatalogEndpoints catalog) {
        super(catalog);
    }

    /**
     * JAX-RS 资源退出时释放由该实例独占的实体管理器工厂。
     */
    @jakarta.annotation.PreDestroy
    public void releaseCatalog() {
        closeCatalog();
    }
}
