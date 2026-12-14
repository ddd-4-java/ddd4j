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
package io.ddd4j.web.micronaut;
import java.util.Optional;
import java.util.Objects;
import java.util.Map;
import java.util.Locale;
import java.util.HashMap;
import io.ddd4j.web.core.context.WebRequestLifecycle;
import io.ddd4j.web.core.context.WebRequestData;
import io.ddd4j.web.core.context.WebRequestContextFactory;
import io.ddd4j.web.core.context.WebRequestContext;
import io.ddd4j.web.core.context.WebHeaders;
import io.ddd4j.web.core.context.RequestIdGenerator;
import io.ddd4j.web.core.context.ClientIpResolver;

import io.ddd4j.web.core.auth.BearerSubjectAuthenticator;
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator.Authentication;
import io.ddd4j.web.core.auth.PathWebAccessPolicy;
import io.ddd4j.web.core.context.*;
import io.ddd4j.web.core.idempotency.CacheIdempotencyGuard;
import io.ddd4j.web.core.idempotency.WebIdempotencyLifecycle;
import io.ddd4j.web.core.observability.WebOtelSupport;
import io.micronaut.core.propagation.MutablePropagatedContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.http.filter.FilterContinuation;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import jakarta.inject.Inject;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.net.InetSocketAddress;
import java.util.*;

/**
 * Micronaut 4 Filter Method 请求上下文、Bearer Subject 与幂等适配器。
 *
 * <p>集成 OTel 分布式追踪：通过 {@link WebOtelSupport} 反射调用 WebOtelIntegration。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ServerFilter(ServerFilter.MATCH_ALL_PATTERN)
public final class Ddd4jMicronautWebFilter {

    /**
     * 根据框架请求元数据装配共用 Web 请求上下文。
     */
    private final WebRequestContextFactory contextFactory;
    /**
     * 开启和关闭当前 Web 请求上下文的组件。
     */
    private final WebRequestLifecycle requestLifecycle;
    /**
     * 在请求处理阶段获取及释放幂等保护的组件。
     */
    private final Optional<WebIdempotencyLifecycle> idempotencyLifecycle;

    /**
     * 根据 Micronaut Web 配置创建请求过滤器。
     *
     * @param configuration Web 配置
     */
    @Inject
    public Ddd4jMicronautWebFilter(Ddd4jMicronautWebConfiguration configuration) {
        Ddd4jMicronautWebConfiguration config = Objects.requireNonNull(configuration,
                "configuration must not be null");
        ClientIpResolver clientIpResolver = config.isTrustForwardedHeaders()
                ? ClientIpResolver.trustedProxy() : ClientIpResolver.remoteAddressOnly();
        this.contextFactory = new WebRequestContextFactory(RequestIdGenerator.uuid(), clientIpResolver);
        this.requestLifecycle = new WebRequestLifecycle(new BearerSubjectAuthenticator(),
                new PathWebAccessPolicy(config.getPublicPaths(), config.getDefaultAuthenticationMode()));
        this.idempotencyLifecycle = config.isIdempotencyEnabled()
                ? Optional.of(new WebIdempotencyLifecycle(
                new CacheIdempotencyGuard(config.getIdempotencyCacheName()), config.getIdempotencyTtl()))
                : Optional.empty();
    }

    /**
     * 使用指定上下文、认证及幂等组件创建过滤器。
     *
     * @param contextFactory       请求上下文工厂
     * @param requestLifecycle     请求生命周期
     * @param idempotencyLifecycle 幂等生命周期，可为空
     */
    public Ddd4jMicronautWebFilter(WebRequestContextFactory contextFactory, WebRequestLifecycle requestLifecycle,
                                   WebIdempotencyLifecycle idempotencyLifecycle) {
        this.contextFactory = Objects.requireNonNull(contextFactory, "contextFactory must not be null");
        this.requestLifecycle = Objects.requireNonNull(requestLifecycle, "requestLifecycle must not be null");
        this.idempotencyLifecycle = Optional.ofNullable(idempotencyLifecycle);
    }

    /**
     * 尝试关闭请求作用域，清理故障不打断响应处理。
     *
     * @param scope 需要在当前请求结束后关闭的作用域
     */
    private static void closeScope(AutoCloseable scope) {
        try {
            scope.close();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 提取请求头，每个有值的请求头保留第一个值。
     *
     * @param request 当前框架 HTTP 请求或交换上下文
     * @return 供请求上下文读取的请求头映射
     */
    private static Map<String, String> extractRequestHeaders(HttpRequest<?> request) {
        Map<String, String> headers = new HashMap<>();
        request.getHeaders().forEach((k, v) -> {
            if (Objects.nonNull(v) && !v.isEmpty()) {
                headers.put(k, v.get(0));
            }
        });
        return headers;
    }

    /**
     * 建立请求上下文并在响应或异常后结束会话与追踪。
     *
     * @param request           Micronaut 请求
     * @param continuation      下游过滤链
     * @param propagatedContext 可传播上下文
     * @return 下游响应流
     */
    @RequestFilter
    @ExecuteOn(TaskExecutors.BLOCKING)
    public Publisher<MutableHttpResponse<?>> filter(HttpRequest<?> request,
                                                    FilterContinuation<Publisher<MutableHttpResponse<?>>> continuation,
                                                    MutablePropagatedContext propagatedContext) {
        // OTel: 提取上游 TraceContext 并开启 SERVER span
        Map<String, String> headers = extractRequestHeaders(request);
        Object span = WebOtelSupport.startServerSpan(
                request.getMethodName(), request.getPath(), headers);

        WebRequestContext requestContext;
        Optional<Authentication> authentication;
        try {
            requestContext = createContext(request);
            authentication = requestLifecycle.authenticateInScope(requestContext);
        } catch (RuntimeException exception) {
            WebOtelSupport.recordError(span, exception);
            WebOtelSupport.endServerSpan(span, 500);
            throw exception;
        }
        propagatedContext.add(new Ddd4jMicronautContext(requestContext,
                authentication.map(Authentication::subject)));
        Optional<WebIdempotencyLifecycle.Scope> idempotencyScope = idempotencyLifecycle.flatMap(lifecycle ->
                lifecycle.open(requestContext, request.getHeaders().get(WebHeaders.IDEMPOTENCY_KEY)));
        Publisher<MutableHttpResponse<?>> downstream;
        AutoCloseable otelScope = WebOtelSupport.activate(span);
        try {
            downstream = continuation.proceed();
        } catch (RuntimeException exception) {
            WebOtelSupport.recordError(span, exception);
            WebOtelSupport.endServerSpan(span, 500);
            closeIdempotency(idempotencyScope, false);
            throw exception;
        } finally {
            closeScope(otelScope);
        }
        return Flux.from(downstream)
                .doOnNext(response -> {
                    addResponseHeaders(response, requestContext);
                    closeIdempotency(idempotencyScope, response.getStatus().getCode() < 400);
                    // OTel: 结束 span
                    WebOtelSupport.endServerSpan(span, response.getStatus().getCode());
                })
                .doOnError(throwable -> {
                    WebOtelSupport.recordError(span, throwable);
                    WebOtelSupport.endServerSpan(span, 500);
                    closeIdempotency(idempotencyScope, false);
                })
                .doOnCancel(() -> {
                    WebOtelSupport.recordError(span, new RuntimeException("cancelled"));
                    WebOtelSupport.endServerSpan(span, 500);
                    closeIdempotency(idempotencyScope, false);
                });
    }

    /**
     * 从框架请求提取租户、跟踪标识、认证和路由信息，组装共用上下文。
     *
     * @param request 当前框架 HTTP 请求
     * @return 供上下文和认证处理链使用的请求上下文
     */
    private WebRequestContext createContext(HttpRequest<?> request) {
        InetSocketAddress remoteAddress = request.getRemoteAddress();
        String remoteHost = Objects.nonNull(remoteAddress) && Objects.nonNull(remoteAddress.getAddress())
                ? remoteAddress.getAddress().getHostAddress() : "unknown";
        return contextFactory.create(new WebRequestData(
                request.getHeaders().get(WebHeaders.REQUEST_ID),
                request.getHeaders().get(WebHeaders.TRACE_ID),
                request.getHeaders().get(WebHeaders.TENANT_ID),
                request.getHeaders().get(WebHeaders.AUTHORIZATION),
                WebRequestContextFactory.preferredLocale(request.getHeaders().get("Accept-Language")),
                request.getHeaders().get(WebHeaders.FORWARDED_FOR),
                request.getHeaders().get("X-Real-IP"),
                remoteHost,
                request.getMethodName(),
                request.getPath()));
    }

    /**
     * 把请求标识和跟踪标识写回 Micronaut 响应。
     *
     * @param response 当前准备写出的 HTTP 响应
     * @param context  当前框架调用所携带的请求上下文
     */
    private void addResponseHeaders(MutableHttpResponse<?> response, WebRequestContext context) {
        response.header(WebHeaders.REQUEST_ID, context.requestId());
        response.header(WebHeaders.TRACE_ID, context.traceId());
    }

    /**
     * 请求结束后按成功状态完成或释放已取得的幂等作用域。
     *
     * @param scope      可完成或释放的幂等作用域
     * @param successful 请求是否按正常业务结果完成
     */
    private void closeIdempotency(Optional<WebIdempotencyLifecycle.Scope> scope, boolean successful) {
        scope.ifPresent(idempotencyScope -> {
            if (successful) {
                idempotencyScope.complete();
            }
            idempotencyScope.close();
        });
    }
}
