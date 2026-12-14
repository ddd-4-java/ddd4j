/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.web.webmvc;

import io.ddd4j.core.ProfileManager;
import io.ddd4j.core.constant.Constants;
import io.ddd4j.core.health.RuntimeReadinessRegistry;
import io.ddd4j.web.core.auth.AuthenticationMode;
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator;
import io.ddd4j.web.core.auth.PathWebAccessPolicy;
import io.ddd4j.web.core.auth.WebAccessPolicy;
import io.ddd4j.web.core.context.ClientIpResolver;
import io.ddd4j.web.core.context.RequestIdGenerator;
import io.ddd4j.web.core.context.WebRequestContextFactory;
import io.ddd4j.web.core.context.WebRequestLifecycle;
import io.ddd4j.web.core.error.DefaultWebExceptionTranslator;
import io.ddd4j.web.core.error.WebExceptionTranslator;
import io.ddd4j.web.core.health.ReadinessEndpoint;
import io.ddd4j.web.core.idempotency.CacheIdempotencyGuard;
import io.ddd4j.web.core.idempotency.WebIdempotencyLifecycle;
import io.ddd4j.web.webmvc.config.LocalResourceProperteis;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Role;
import org.springframework.core.env.Environment;
import org.springframework.extension.context.NestedMessageSource;
import org.springframework.extension.web.servlet.i18n.XHeaderLocaleResolver;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.filter.RequestContextFilter;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;

import java.util.Arrays;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Spring WebMVC 默认配置。
 * <p>装配 Profile 管理器、请求上下文过滤器、国际化解析器、验证器及自定义配置器。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Configuration(proxyBeanMethods = false)
public class DefaultWebMvcConfiguration {

    /**
     * Profile 管理器：根据活跃环境配置切换。
     *
     * @param environment Spring 环境
     * @return 配置或处理后的组件
     */
    @Bean
    public ProfileManager profileManager(Environment environment) {
        return new ProfileManager(environment::getActiveProfiles);
    }

    /**
     * 请求上下文过滤器（线程上下文可继承）。
     *
     * @return 配置或处理后的组件
     */
    @Bean(name = "ddd4jRequestContextFilter")
    public RequestContextFilter requestContextFilter() {
        RequestContextFilter contextFilter = new RequestContextFilter();
        contextFilter.setThreadContextInheritable(true);
        return contextFilter;
    }

    /*########### SpringMVC本地化支持 ###########*/

    /* 参考 ：
			http://blog.csdn.net/wutbiao/article/details/7454345
			http://yvonxiao.iteye.com/blog/1005183
		*/

    /**
     * 语言切换拦截器。
     *
     * @return 配置或处理后的组件
     */
    @Bean
    public LocaleChangeInterceptor localeChangeInterceptor() {
        LocaleChangeInterceptor localeChangeInterceptor = new LocaleChangeInterceptor();
        localeChangeInterceptor.setParamName(Constants.LANG_PARAM_NAME);
        return localeChangeInterceptor;
    }

    /**
     * 区域解析器（基于请求头 X-Locale）。
     *
     * @return 配置或处理后的组件
     */
    @Bean
    public LocaleResolver localeResolver() {

        XHeaderLocaleResolver xheaderLocaleResolver = new XHeaderLocaleResolver();
        xheaderLocaleResolver.setDefaultLocale(Locale.getDefault());
        xheaderLocaleResolver.setDefaultTimeZone(TimeZone.getDefault());
        return xheaderLocaleResolver;
    }

    /**
     * MVC 验证器（集成国际化消息源）。
     *
     * @param messageSource 消息源
     * @return 配置或处理后的组件
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    @Primary
    public LocalValidatorFactoryBean mvcValidator(NestedMessageSource messageSource) {
        LocalValidatorFactoryBean factoryBean = new LocalValidatorFactoryBean();
        factoryBean.setValidationMessageSource(messageSource);
        return factoryBean;
    }

    /**
     * 创建或配置 bearerSubjectAuthenticator 组件。
     *
     * @return 配置或处理后的结果
     */
    @Bean
    public BearerSubjectAuthenticator bearerSubjectAuthenticator() {
        return new BearerSubjectAuthenticator();
    }

    /**
     * 创建或配置 webExceptionTranslator 组件。
     *
     * @return 配置或处理后的结果
     */
    @Bean
    public WebExceptionTranslator webExceptionTranslator() {
        return new DefaultWebExceptionTranslator();
    }

    /**
     * 创建或配置 ddd4jWebMvcExceptionHandler 组件。
     *
     * @param exceptionTranslator 异常转换器
     * @return 配置或处理后的结果
     */
    @Bean
    public Ddd4jWebMvcExceptionHandler ddd4jWebMvcExceptionHandler(WebExceptionTranslator exceptionTranslator) {
        return new Ddd4jWebMvcExceptionHandler(exceptionTranslator);
    }

    /**
     * 创建或配置 webAccessPolicy 组件。
     *
     * @param environment Spring 环境
     * @return 配置或处理后的结果
     */
    @Bean
    public WebAccessPolicy webAccessPolicy(Environment environment) {
        String[] publicPaths = environment.getProperty("ddd4j.web.public-paths", String[].class,
                new String[]{"/health", "/health/readiness", "/health/liveness", ReadinessEndpoint.PATH,
                        "/assets/**", "/webjars/**"});
        return new PathWebAccessPolicy(Arrays.asList(publicPaths), AuthenticationMode.REQUIRED);
    }

    /**
     * 创建或配置 webRequestContextFactory 组件。
     *
     * @param environment Spring 环境
     * @return 配置或处理后的结果
     */
    @Bean
    public WebRequestContextFactory webRequestContextFactory(Environment environment) {
        boolean trustForwardedHeaders = environment.getProperty("ddd4j.web.trust-forwarded-headers",
                Boolean.class, false);
        ClientIpResolver clientIpResolver = trustForwardedHeaders
                ? ClientIpResolver.trustedProxy() : ClientIpResolver.remoteAddressOnly();
        return new WebRequestContextFactory(RequestIdGenerator.uuid(), clientIpResolver);
    }

    /**
     * 创建或配置 webRequestLifecycle 组件。
     *
     * @param authenticator Bearer 认证器
     * @param accessPolicy  方法参数
     * @return 配置或处理后的结果
     */
    @Bean
    public WebRequestLifecycle webRequestLifecycle(BearerSubjectAuthenticator authenticator,
                                                   WebAccessPolicy accessPolicy) {
        return new WebRequestLifecycle(authenticator, accessPolicy);
    }

    /**
     * 创建或配置 webIdempotencyLifecycle 组件。
     *
     * @return 配置或处理后的结果
     */
    @Bean
    public WebIdempotencyLifecycle webIdempotencyLifecycle() {
        return new WebIdempotencyLifecycle(new CacheIdempotencyGuard());
    }

    /**
     * 创建或配置 ddd4jWebMvcInterceptor 组件。
     *
     * @param contextFactory       请求上下文工厂
     * @param requestLifecycle     请求生命周期
     * @param idempotencyLifecycle 方法参数
     * @return 配置或处理后的结果
     */
    @Bean
    public Ddd4jWebMvcInterceptor ddd4jWebMvcInterceptor(WebRequestContextFactory contextFactory,
                                                         WebRequestLifecycle requestLifecycle,
                                                         WebIdempotencyLifecycle idempotencyLifecycle) {
        return new Ddd4jWebMvcInterceptor(contextFactory, requestLifecycle, idempotencyLifecycle);
    }

    /**
     * 注册不依赖 Spring Boot Actuator 的显式 readiness 端点。
     *
     * @param readinessRegistry 就绪状态注册表
     * @return 配置或处理后的组件
     */
    @Bean
    public Ddd4jWebMvcReadinessController ddd4jWebMvcReadinessController(
            RuntimeReadinessRegistry readinessRegistry) {
        return new Ddd4jWebMvcReadinessController(readinessRegistry);
    }

    /**
     * 自定义 WebMVC 配置器。
     *
     * @param localeChangeInterceptor 语言环境切换拦截器
     * @param localResourceProperteis 本地资源配置
     * @param ddd4jWebMvcInterceptor  DDD4J Web 拦截器
     * @return 配置或处理后的组件
     */
    @Bean
    public DefaultWebMvcConfigurer defaultWebMvcConfigurer(LocalResourceProperteis localResourceProperteis,
                                                           LocaleChangeInterceptor localeChangeInterceptor,
                                                           Ddd4jWebMvcInterceptor ddd4jWebMvcInterceptor) {
        return new DefaultWebMvcConfigurer(localResourceProperteis, localeChangeInterceptor, ddd4jWebMvcInterceptor);
    }

}
