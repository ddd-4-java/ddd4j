package io.ddd4j.sample.javalin.cqrs;

import com.google.common.collect.ImmutableList;
import com.google.common.eventbus.EventBus;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.guice.command.javalin.JavalinCommandBus;
import io.ddd4j.guice.event.GuiceDomainEventPublisher;
import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.javalin.cqrs.adapter.web.route.CatalogTradeRoutes;
import io.javalin.Javalin;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Javalin 四表商品交易，使用 Javalin 命令工厂和领域事件发布器。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public final class JavalinCqrsApplication {
    /**
     * 未指定监听端口时使用的默认端口。
     */
    public static final int DEFAULT_PORT = 7001;

    /**
     * 限制调用方直接创建 <code>JavalinCqrsApplication</code> 实例。
     */
    private JavalinCqrsApplication() {
    }

    /**
     * 按启动参数配置 HTTP 端口，启动 Javalin CQRS 示例并注册关闭钩子。
     *
     * @param args 应用启动参数
     */
    public static void main(String[] args) {
        Javalin app = startCatalog(parsePort(args), CatalogRuntime::start, new EventBus());
        log.info("Javalin CQRS catalog listening {}", app.port());
        Runtime.getRuntime().addShutdownHook(new Thread(app::stop, "javalin-catalog-cqrs-close"));
    }

    /**
     * 启动启用了命令路由和事件发布的商品交易 CQRS 应用。
     *
     * @param port       当前 HTTP 示例要监听的端口
     * @param initialize 按框架发布器创建商品交易操作的工厂
     * @param events     转发当前应用领域事件的事件总线
     * @return 已启动的 HTTP 示例服务
     */
    static Javalin startCatalog(int port, Function<DomainEventPublisher, CatalogApi> initialize, EventBus events) {
        CatalogApi api = initialize.apply(new GuiceDomainEventPublisher(events));
        CatalogCqrs catalog = CatalogRuntime.cqrs(api, JavalinCommandBus.create(ImmutableList.of(CatalogCqrs.executor(api))));
        Javalin app = Javalin.create(config -> {
            config.showJavalinBanner = false;
        });
        app.routes(() -> CatalogTradeRoutes.register(catalog));
        try {
            return app.start(port);
        } catch (RuntimeException | Error failure) {
            try {
                app.stop();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * 从命令行读取监听端口，缺省时使用示例默认端口。
     *
     * @param args 应用启动时提供的命令行参数
     * @return 当前应用启动时使用的端口
     */
    private static int parsePort(String[] args) {
        if (Objects.isNull(args) || args.length == 0) {
            return DEFAULT_PORT;
        }
        try {
            return Integer.parseInt(args[0]);
        } catch (NumberFormatException exception) {
            log.warn("[Bootstrap] invalid port arg, fallback to {}", DEFAULT_PORT, exception);
            return DEFAULT_PORT;
        }
    }
}
