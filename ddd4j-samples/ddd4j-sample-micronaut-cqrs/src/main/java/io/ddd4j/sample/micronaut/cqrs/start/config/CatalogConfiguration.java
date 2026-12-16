package io.ddd4j.sample.micronaut.cqrs.start.config;

import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.micronaut.cqrs.start.command.CatalogCommandExecutor;
import io.micronaut.context.annotation.Factory;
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
     * 将当前应用的交易服务绑定到命令总线。
     *
     * @param executor 持有本应用交易服务的执行器
     * @param commands 当前宿主的命令总线
     * @return 读写分离交易入口
     */
    @Singleton
    public CatalogCqrs catalog(CatalogCommandExecutor executor, CommandBus commands) {
        return CatalogRuntime.cqrs(executor.api(), commands);
    }
}
