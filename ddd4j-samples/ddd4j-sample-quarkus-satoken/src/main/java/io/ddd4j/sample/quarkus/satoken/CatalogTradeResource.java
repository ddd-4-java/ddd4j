package io.ddd4j.sample.quarkus.satoken;

import io.ddd4j.sample.order.adapter.http.CatalogApi;
import io.ddd4j.sample.order.adapter.http.CatalogResource;
import io.quarkus.runtime.Startup;
import javax.inject.Singleton;
import javax.inject.Inject;
import javax.ws.rs.Path;
import javax.ws.rs.core.Context;

/** Quarkus \u5546\u54c1\u4ea4\u6613 HTTP \u5165\u53e3\uff0c\u8f6c\u53d1\u5546\u54c1\u548c\u8ba2\u5355\u8bf7\u6c42\u5230\u5171\u7528\u7684\u4ea4\u6613\u7528\u4f8b\u3002 */
@Startup
@Singleton
@Path("/orders/catalog")
public class CatalogTradeResource extends CatalogResource {
    /**
     * 将传入的商品交易操作绑定到 HTTP 入口。
     * RESTEasy 4 通过参数上的 {@code @Context} 识别资源构造器，依赖由 Quarkus CDI 提供。
     *
     * @param catalog 已装配的商品交易 HTTP 操作
     */
    @Inject
    public CatalogTradeResource(@Context CatalogApi catalog) {
        super(catalog);
    }
}
