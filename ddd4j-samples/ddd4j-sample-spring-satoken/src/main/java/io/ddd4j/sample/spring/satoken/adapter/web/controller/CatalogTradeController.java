package io.ddd4j.sample.spring.satoken.adapter.web.controller;

import io.ddd4j.sample.adapter.http.spring.CatalogCache;
import io.ddd4j.sample.adapter.http.spring.SpringCatalogController;
import io.ddd4j.sample.app.CatalogService;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 将当前 Servlet 宿主接入共享商品交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestController
@RequestMapping(path = "/orders/catalog", produces = "application/json")
public class CatalogTradeController extends SpringCatalogController {
    /**
     * 共享当前 WAR 的应用服务和商品缓存。
     *
     * @param service 当前宿主装配的商品与订单服务
     * @param cache   按租户和商品编码隔离的详情缓存
     */
    public CatalogTradeController(CatalogService service, CatalogCache cache) {
        super(service, cache);
    }
}
