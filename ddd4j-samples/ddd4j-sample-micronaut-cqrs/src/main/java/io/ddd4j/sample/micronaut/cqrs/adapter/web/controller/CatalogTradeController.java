package io.ddd4j.sample.micronaut.cqrs.adapter.web.controller;

import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.adapter.http.micronaut.MicronautCatalogController;
import io.micronaut.context.annotation.Context;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Header;
import io.micronaut.http.annotation.PathVariable;
import io.micronaut.http.annotation.Post;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;

/**
 * Micronaut 商品交易 HTTP 入口，接入示例的命令总线及订单投影。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Context
@Controller("/orders/catalog")
@ExecuteOn(TaskExecutors.BLOCKING)
public class CatalogTradeController extends MicronautCatalogController {
    /**
     * 共用的商品交易用例入口。
     */
    private final CatalogCqrs catalog;

    /**
     * 注入已由宿主装配的交易入口。
     *
     * @param catalog 商品与订单操作
     */
    public CatalogTradeController(CatalogCqrs catalog) {
        super(catalog);
        this.catalog = catalog;
    }

    /**
     * 通过读取已提交订单重建订单投影。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @Post("/projections/orders/{code}")
    public HttpResponse<String> project(@Header("X-Tenant-Id") String tenant,
                                        @PathVariable("code") String code) {
        return respond(catalog.project(tenant, code));
    }
}
