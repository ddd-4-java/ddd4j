package io.ddd4j.sample.dropwizard.cqrs;

import io.ddd4j.dropwizard.command.DropwizardCommandBus;
import io.ddd4j.sample.order.adapter.http.CatalogApi;
import io.ddd4j.sample.order.adapter.http.CatalogCqrs;
import io.ddd4j.sample.order.adapter.http.CatalogCqrsResource;
import io.ddd4j.sample.order.start.CatalogRuntime;
import io.dropwizard.Application;
import javax.ws.rs.Path;

import java.util.Collections;

/**
 * Dropwizard 商品交易 HTTP 入口，接入示例的命令总线及订单投影。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Path("/orders/catalog")
public class CatalogTradeResource extends CatalogCqrsResource {
    /**
     * 使用示例的默认运行配置组装商品交易资源。
     */
    public CatalogTradeResource() {
        this(CatalogRuntime.start());
    }

    /**
     * 将传入的商品交易操作绑定到 HTTP 入口。
     *
     * @param api 共用的商品交易 HTTP 操作
     */
    public CatalogTradeResource(CatalogApi api) {
        super(new CatalogCqrs(api, new DropwizardCommandBus(Collections.singletonList(CatalogCqrs.executor(api)))));
    }

    /**
     * 使用当前 Dropwizard 应用和交易执行器装配命令总线。
     *
     * @param app 注册该资源的应用
     * @param api 接收商品和订单操作的接口
     */
    public CatalogTradeResource(Application<?> app, CatalogApi api) {
        super(new CatalogCqrs(api, DropwizardCommandBus.create(app, Collections.singletonList(CatalogCqrs.executor(api)))));
    }
}
