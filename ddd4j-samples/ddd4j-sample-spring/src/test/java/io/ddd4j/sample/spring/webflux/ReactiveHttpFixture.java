package io.ddd4j.sample.spring.webflux;

import io.ddd4j.sample.adapter.http.endpoint.ReactiveCatalogApi;
import io.ddd4j.sample.bootstrap.ReactiveCatalogRuntime;
import io.ddd4j.sample.infrastructure.r2dbc.R2dbcTradeSession;
import io.ddd4j.spring.event.SpringDomainEventPublisher;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.Environment;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.http.server.reactive.ReactorHttpHandlerAdapter;
import org.springframework.util.StringUtils;
import org.springframework.web.server.adapter.WebHttpHandlerBuilder;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;


/**
 * 用临时 HTTP 端口验证响应式订单、语言解析和 R2DBC 事务的测试配置。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Configuration(proxyBeanMethods = false)
@Import({SampleReactiveConfiguration.class, ReactiveCatalogTradeController.class})
class ReactiveHttpFixture {
    /**
     * 先初始化上下文再监听端口，关闭上下文时停止接收请求。
     *
     * @param configuration 应用配置，可导入额外的请求观察器
     * @param args          本次测试的连接参数
     * @return 独立持有 HTTP 服务的应用上下文
     */
    static AnnotationConfigApplicationContext start(Class<?> configuration, String... args) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        try {
            context.getEnvironment().getPropertySources().addFirst(new SimpleCommandLinePropertySource(args));
            context.register(configuration);
            context.refresh();
            ReactorHttpHandlerAdapter handler = new ReactorHttpHandlerAdapter(
                    WebHttpHandlerBuilder.applicationContext(context).build());
            DisposableServer server = HttpServer.create()
                    .host("127.0.0.1")
                    .port(0)
                    .handle(handler).bindNow();
            context.addApplicationListener(event -> {
                if (event instanceof ContextClosedEvent) {
                    server.disposeNow();
                }
            });
            context.getBeanFactory().registerSingleton("orderHttpServer", server);
            return context;
        } catch (RuntimeException | Error failure) {
            context.close();
            throw failure;
        }
    }

    /**
     * 只在配置阶段选择数据库地址，保留兼容的 JDBC 地址转换。
     *
     * @param environment 宿主环境
     * @param publisher   提交后的领域事件发布器
     * @return 响应式交易端点
     */
    @Bean
    public ReactiveCatalogApi catalog(Environment environment, ApplicationEventPublisher publisher) {
        String url = environment.getProperty("CATALOG_R2DBC_URL");
        if (!StringUtils.hasText(url)) {
            url = environment.getRequiredProperty("CATALOG_JDBC_URL");
        }
        return ReactiveCatalogRuntime.start(R2dbcTradeSession.open(url,
                        environment.getRequiredProperty("CATALOG_DB_USER"), environment.getRequiredProperty("CATALOG_DB_PASSWORD")),
                new SpringDomainEventPublisher(publisher));
    }
}
