package io.ddd4j.sample.spring.webflux;

import io.ddd4j.cache.CacheKit;
import io.ddd4j.core.cache.Cache;
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator;
import io.ddd4j.web.core.auth.WebAccessPolicy;
import io.ddd4j.web.core.context.WebRequestContextFactory;
import io.ddd4j.web.core.context.WebRequestLifecycle;
import io.ddd4j.web.core.idempotency.CacheIdempotencyGuard;
import io.ddd4j.web.core.idempotency.WebIdempotencyLifecycle;
import io.ddd4j.web.webflux.Ddd4jWebFluxFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.annotation.Order;
import org.springframework.extension.web.server.i18n.XHeaderLocaleContextResolver;
import org.springframework.web.reactive.config.DelegatingWebFluxConfiguration;
import org.springframework.web.reactive.handler.WebFluxResponseStatusExceptionHandler;
import org.springframework.web.server.i18n.LocaleContextResolver;

/**
 * 显式原生 WebFlux 模式，保留外部 ddd4j 提供的 localeContextResolver 名称。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Configuration(proxyBeanMethods = false)
public class SampleReactiveConfiguration extends DelegatingWebFluxConfiguration {
    /**
     * 保留 WebFlux 为未匹配地址生成的原生 HTTP 状态。
     *
     * @return 注册到 WebFlux 异常处理链的状态处理器
     */
    @Bean
    @Order(-3)
    public WebFluxResponseStatusExceptionHandler catalogHttpStatusHandler() {
        return new WebFluxResponseStatusExceptionHandler();
    }

    /**
     * 注册处理幂等请求的本地缓存，并在应用关闭时注销本 Bean 创建的实例。
     *
     * @return 按所有权注销缓存的关闭回调
     */
    @Bean(destroyMethod = "close")
    public AutoCloseable catalogIdempotencyCache() {
        String name = "ddd4j-web-idempotency";
        Cache<String, Object> cache = CacheKit.buildLocalIfAbsent(name, 300L);
        return () -> CacheKit.unregisterLocalIfOwned(name, cache);
    }

    /**
     * 沿用父配置提供的语言区域解析器。
     *
     * @return 原生配置默认解析器；实际 WebHttpHandler 使用外部配置的 localeContextResolver
     */
    @Override
    @Bean("nativeWebFluxLocaleContextResolver")
    public LocaleContextResolver localeContextResolver() {
        return super.localeContextResolver();
    }

    /**
     * @return 优先使用请求中指定的语言，原生解析器保留为单独的候选
     */
    @Bean("localeContextResolver")
    @Primary
    public LocaleContextResolver requestLocaleResolver() {
        return new XHeaderLocaleContextResolver();
    }

    /**
     * @return 在订阅期间维护 DDD4J 请求上下文和支付幂等策略
     */
    @Bean
    public Ddd4jWebFluxFilter requestLifecycle() {
        return new Ddd4jWebFluxFilter(new WebRequestContextFactory(),
                new WebRequestLifecycle(new BearerSubjectAuthenticator(), WebAccessPolicy.disabled()),
                new WebIdempotencyLifecycle(new CacheIdempotencyGuard()));
    }
}
