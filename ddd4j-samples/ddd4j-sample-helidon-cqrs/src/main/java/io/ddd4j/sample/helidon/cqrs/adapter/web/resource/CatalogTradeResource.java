package io.ddd4j.sample.helidon.cqrs.adapter.web.resource;

import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.adapter.http.jaxrs.CatalogCqrsResource;
import jakarta.ws.rs.Path;


/**
 * Helidon 商品交易 HTTP 入口，接入示例的命令总线及订单投影。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Path("/orders/catalog")
public class CatalogTradeResource extends CatalogCqrsResource {
    /**
     * 注入已由宿主装配的交易入口。
     *
     * @param catalog 商品与订单操作
     */
    public CatalogTradeResource(CatalogCqrs catalog) {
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
