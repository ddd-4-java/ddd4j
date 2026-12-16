package io.ddd4j.sample.quarkus.cqrs.start.config;

import io.ddd4j.cache.CacheKit;
import io.ddd4j.core.cache.Cache;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.quarkus.cqrs.start.command.CatalogCommandExecutor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * 在宿主启动时装配交易入口，HTTP 请求复用当前应用的实例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Singleton
public class CatalogConfiguration {
    /**
     * 订单幂等拦截器查询的本地缓存名称。
     */
    private static final String CACHE_NAME = "ddd4j-web-idempotency";
    /**
     * 当前资源创建且负责注销的幂等请求缓存。
     */
    private Cache<String, Object> ownedCache;

    /**
     * 将当前应用的交易服务绑定到命令总线。
     *
     * @param executor 持有本应用交易服务的执行器
     * @param commands 当前宿主的命令总线
     * @return 读写分离交易入口
     */
    @Produces
    @Singleton
    public CatalogCqrs catalog(CatalogCommandExecutor executor, CommandBus commands) {
        return CatalogRuntime.cqrs(executor.api(), commands);
    }


    /**
     * 注册处理幂等请求的本地缓存，保留本配置创建的缓存引用。
     */
    @PostConstruct
    void registerIdempotencyCache() {
        ownedCache = CacheKit.buildLocalIfAbsent(CACHE_NAME, 300L);
    }

    /**
     * 仅注销由本配置注册的幂等请求缓存。
     */
    @PreDestroy
    void closeIdempotencyCache() {
        CacheKit.unregisterLocalIfOwned(CACHE_NAME, ownedCache);
    }
}
