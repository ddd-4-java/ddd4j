package io.ddd4j.sample.micronaut.satoken.start.config;

import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Value;
import jakarta.inject.Singleton;

/**
 * 在宿主启动时装配交易入口，HTTP 请求复用当前应用的实例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Factory
public class CatalogConfiguration {
    /**
     * 按运行框架提供的连接配置初始化商品交易 HTTP 入口。
     *
     * @param url       商品交易数据库的 JDBC 地址
     * @param username  数据库账号
     * @param password  数据库账号密码
     * @param publisher 商品交易领域事件发布器
     * @return 当前应用的交易入口
     */
    @Bean(preDestroy = "close")
    @Singleton
    public CatalogApi catalog(
            @Value("${catalog.jdbc.url}") String url,
            @Value("${catalog.db.user}") String username,
            @Value("${catalog.db.password}") String password,
            DomainEventPublisher publisher) {
        return CatalogRuntime.start(url, username, password, publisher);
    }
}
