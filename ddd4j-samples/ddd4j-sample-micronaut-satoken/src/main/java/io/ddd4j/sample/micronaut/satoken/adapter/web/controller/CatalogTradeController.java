package io.ddd4j.sample.micronaut.satoken.adapter.web.controller;

import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.micronaut.MicronautCatalogController;
import io.ddd4j.sample.micronaut.satoken.NativeAuthenticated;
import io.micronaut.context.annotation.Context;
import io.micronaut.http.annotation.*;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;

/**
 * 将当前宿主的鉴权链接入共享商品交易接口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Context
@NativeAuthenticated
@Controller("/orders/catalog")
@ExecuteOn(TaskExecutors.IO)
public class CatalogTradeController extends MicronautCatalogController {

    /**
     * 向当前框架的交易控制器注入共享用例。
     *
     * @param catalog 宿主装配的交易入口
     */
    public CatalogTradeController(CatalogApi catalog) {
        super(catalog);
    }
}
