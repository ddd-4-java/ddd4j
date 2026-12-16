package io.ddd4j.sample.micronaut.adapter.web.controller;

import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.micronaut.MicronautCatalogController;
import io.micronaut.context.annotation.Context;
import io.micronaut.http.annotation.Controller;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;

/**
 * Micronaut 商品交易 HTTP 入口，转发商品和订单请求到共用的交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Context
@Controller("/api")
@ExecuteOn(TaskExecutors.BLOCKING)
public class CatalogTradeController extends MicronautCatalogController {
    /**
     * 注入已由宿主装配的交易入口。
     *
     * @param api 商品与订单操作
     */
    public CatalogTradeController(CatalogApi api) {
        super(api);
    }
}
