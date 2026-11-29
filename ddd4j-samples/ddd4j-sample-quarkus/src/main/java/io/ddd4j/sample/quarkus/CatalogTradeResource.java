package io.ddd4j.sample.quarkus;

import io.ddd4j.sample.order.adapter.http.CatalogResource;
import io.ddd4j.sample.order.start.CatalogRuntime;
import javax.ws.rs.Path;
import javax.ws.rs.core.Context;
import javax.inject.Inject;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Quarkus \u5546\u54c1\u4ea4\u6613 HTTP \u5165\u53e3\uff0c\u8f6c\u53d1\u5546\u54c1\u548c\u8ba2\u5355\u8bf7\u6c42\u5230\u5171\u7528\u7684\u4ea4\u6613\u7528\u4f8b\u3002 */
@io.quarkus.runtime.Startup
@javax.inject.Singleton
@io.quarkus.arc.properties.IfBuildProperty(name = "sample.goods.standalone", stringValue = "false", enableIfMissing = true)
@Path("/api")
public class CatalogTradeResource extends CatalogResource {
    /**
     * 按运行框架提供的连接配置初始化商品交易 HTTP 入口。
     * RESTEasy 4 通过参数上的 {@code @Context} 识别资源构造器，依赖由 Quarkus CDI 提供。
     *
     * @param url       商品交易数据库的 JDBC 地址
     * @param username  数据库账号
     * @param password  数据库账号密码
     * @param publisher 商品交易领域事件发布器
     */
    @Inject
    public CatalogTradeResource(@Context @ConfigProperty(name = "catalog.jdbc.url") String url,
                                @Context @ConfigProperty(name = "catalog.db.user") String username,
                                @Context @ConfigProperty(name = "catalog.db.password") String password,
                                @Context DomainEventPublisher publisher) {
        super(CatalogRuntime.start(url, username, password, publisher));
    }
}
