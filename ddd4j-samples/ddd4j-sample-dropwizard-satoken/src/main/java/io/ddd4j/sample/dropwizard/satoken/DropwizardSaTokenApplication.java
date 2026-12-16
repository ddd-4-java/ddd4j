package io.ddd4j.sample.dropwizard.satoken;

import com.google.common.collect.ImmutableList;
import io.ddd4j.auth.satoken.subject.SaTokenSubjectProvider;
import io.ddd4j.cache.CacheKit;
import io.ddd4j.core.cache.Cache;
import io.ddd4j.dropwizard.Ddd4jBundle;
import io.ddd4j.dropwizard.i18n.DropwizardI18nProvider;
import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.bootstrap.auth.SaTokenSession;
import io.ddd4j.sample.dropwizard.satoken.adapter.web.resource.CatalogTradeResource;
import io.ddd4j.web.dropwizard.Ddd4jDropwizardWebBundle;
import io.dropwizard.Application;
import io.dropwizard.ConfiguredBundle;
import io.dropwizard.lifecycle.Managed;
import io.dropwizard.setup.Bootstrap;
import io.dropwizard.setup.Environment;

import javax.servlet.DispatcherType;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * 原生 Dropwizard 认证样例；主入口与可调用入口共用全部 Bundle、资源及 Managed。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class DropwizardSaTokenApplication extends Application<AuthConfiguration> {
    /**
     * 当前 HTTP 示例使用的共用商品交易入口。
     */
    private final CatalogEndpoints catalog;
    /**
     * 在请求处理后通知测试或外部观察者的回调。
     */
    private final BiConsumer<String, Boolean> completed;
    /**
     * 用于注册或定位缓存实例的名称。
     */
    private final String cacheName = "dropwizard-satoken-" + java.util.UUID.randomUUID();
    /**
     * 处理当前示例应用登录状态的原生认证组件。
     */
    private SaTokenSession auth;

    /**
     * 使用共享 MySQL 商品交易服务。
     */
    public DropwizardSaTokenApplication() {
        this(CatalogRuntime.start(), (id, clean) -> {
        });
    }

    /**
     * 装配商品服务与 Sa-Token 示例的请求结束回调。
     *
     * @param catalog   商品交易服务
     * @param completed 请求结束后的只读观测器
     */
    public DropwizardSaTokenApplication(CatalogEndpoints catalog, BiConsumer<String, Boolean> completed) {
        this.catalog = Objects.requireNonNull(catalog);
        this.completed = Objects.requireNonNull(completed);
    }

    /**
     * 通过宿主框架的启动入口运行示例。
     *
     * @param args 原生 server/config 参数
     * @throws Exception 启动失败
     */
    public static void main(String[] args) throws Exception {
        new DropwizardSaTokenApplication().run(args);
    }

    /**
     * 在 Dropwizard 引导阶段添加商品交易示例所需的组件。
     *
     * @param bootstrap 当前 Dropwizard 应用的引导对象
     */
    @Override
    public void initialize(Bootstrap<AuthConfiguration> bootstrap) {
        bootstrap.addBundle(new ConfiguredBundle<AuthConfiguration>() {
            @Override
            public void run(AuthConfiguration configuration, Environment environment) {
                environment.lifecycle().manage(new Managed() {
                    private Cache<String, Object> ownedCache;

                    @Override
                    public void start() {
                        auth = new SaTokenSession();
                        try {
                            if (configuration.getDdd4jWeb().isIdempotencyEnabled()) {
                                ownedCache = CacheKit.buildLocalIfAbsent(cacheName, 300);
                            }
                        } catch (RuntimeException | Error failure) {
                            // 原生认证已启动，缓存启动失败时应释放认证资源并保留最初的异常。
                            try (SaTokenSession owner = auth) {
                                auth = null;
                                throw failure;
                            }
                        }
                    }

                    @Override
                    public void stop() {
                        // 即使释放缓存失败，也要关闭本次启动注册的认证组件。
                        try (SaTokenSession owner = auth) {
                            auth = null;
                            CacheKit.unregisterLocalIfOwned(cacheName, ownedCache);
                            ownedCache = null;
                        }
                    }
                });
            }
        });
        bootstrap.addBundle(new Ddd4jBundle<AuthConfiguration>(ImmutableList.of(), ImmutableList.of(), new SaTokenSubjectProvider(), new DropwizardI18nProvider()));
        bootstrap.addBundle(new Ddd4jDropwizardWebBundle<AuthConfiguration>(configuration -> {
            configuration.getDdd4jWeb().setIdempotencyCacheName(cacheName);
            return configuration.getDdd4jWeb();
        }));
    }

    /**
     * 从配置装配商品交易应用并向 Dropwizard 环境注册资源。
     *
     * @param configuration 当前应用加载的认证或交易配置
     * @param environment   用于登记路由、过滤器及生命周期的框架环境
     */
    @Override
    public void run(AuthConfiguration configuration, Environment environment) {
        environment.servlets().addFilter("native-satoken", new NativeRequestFilter(completed))
                .addMappingForUrlPatterns(EnumSet.of(DispatcherType.REQUEST), true, "/*");
        environment.jersey().register(new CatalogTradeResource(catalog));
        environment.jersey().register(new AuthenticationResource(() -> auth));
    }
}
