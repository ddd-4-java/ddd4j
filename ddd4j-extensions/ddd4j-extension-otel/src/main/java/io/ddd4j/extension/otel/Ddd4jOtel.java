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
package io.ddd4j.extension.otel;

import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.util.SubjectKit;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * DDD4J OpenTelemetry 集成入口点。
 *
 * <p>提供：
 * <ul>
 *   <li>统一的 {@link Tracer} 访问（fail-fast 检查 OpenTelemetry 是否就绪）</li>
 *   <li>Span 属性的标准化（tenant.id / user.id / login.id）</li>
 *   <li>从 {@link ThreadContext} 桥接业务上下文到 OTel Span</li>
 *   <li>无 OTel 可用时的 noop fallback（零依赖兼容）</li>
 * </ul>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 4.0.0
 */
public final class Ddd4jOtel {

    /**
     * OTel Tracer 名称（统一前缀，便于在 Jaeger/Tempo 中过滤）。
     */
    public static final String TRACER_NAME = "io.ddd4j";

    /**
     * OTel Meter 名称。与 tracer 保持一致，便于按组件名统一筛选。
     */
    public static final String METER_NAME = TRACER_NAME;

    /**
     * Span 属性键 {@code ddd4j.tenant.id}。
     */
    public static final AttributeKey<String> ATTR_TENANT_ID = AttributeKey.stringKey("ddd4j.tenant.id");
    /**
     * Span 属性键 {@code ddd4j.user.id}。
     */
    public static final AttributeKey<String> ATTR_USER_ID = AttributeKey.stringKey("ddd4j.user.id");
    /**
     * Span 属性键 {@code ddd4j.login.id}。
     */
    public static final AttributeKey<String> ATTR_LOGIN_ID = AttributeKey.stringKey("ddd4j.login.id");
    /**
     * Span 属性键 {@code ddd4j.user.code}。
     */
    public static final AttributeKey<String> ATTR_USER_CODE = AttributeKey.stringKey("ddd4j.user.code");
    /**
     * Span 属性键 {@code ddd4j.request.id}。
     */
    public static final AttributeKey<String> ATTR_REQUEST_ID = AttributeKey.stringKey("ddd4j.request.id");
    /**
     * Span 属性键 {@code ddd4j.event.type}。
     */
    public static final AttributeKey<String> ATTR_DOMAIN_EVENT_TYPE = AttributeKey.stringKey("ddd4j.event.type");
    /**
     * Span 属性键 {@code ddd4j.aggregate.type}。
     */
    public static final AttributeKey<String> ATTR_AGGREGATE_TYPE = AttributeKey.stringKey("ddd4j.aggregate.type");
    /**
     * Span 属性键 {@code ddd4j.aggregate.id}。
     */
    public static final AttributeKey<String> ATTR_AGGREGATE_ID = AttributeKey.stringKey("ddd4j.aggregate.id");
    /**
     * Span 属性键 {@code ddd4j.query.type}。
     */
    public static final AttributeKey<String> ATTR_QUERY_TYPE = AttributeKey.stringKey("ddd4j.query.type");
    /**
     * Span 属性键 {@code ddd4j.projection.name}。
     */
    public static final AttributeKey<String> ATTR_PROJECTION_NAME = AttributeKey.stringKey("ddd4j.projection.name");
    /**
     * Span 属性键 {@code ddd4j.cache.biz}。
     */
    public static final AttributeKey<String> ATTR_CACHE_BIZ = AttributeKey.stringKey("ddd4j.cache.biz");
    /**
     * Span 属性键 {@code ddd4j.cache.backend}。
     */
    public static final AttributeKey<String> ATTR_CACHE_BACKEND = AttributeKey.stringKey("ddd4j.cache.backend");
    /**
     * Span 属性键 {@code ddd4j.cache.hit}。
     */
    public static final AttributeKey<Boolean> ATTR_CACHE_HIT = AttributeKey.booleanKey("ddd4j.cache.hit");
    /**
     * Span 属性键 {@code messaging.system}。
     */
    public static final AttributeKey<String> ATTR_MESSAGING_SYSTEM = AttributeKey.stringKey("messaging.system");
    /**
     * Span 属性键 {@code messaging.destination}。
     */
    public static final AttributeKey<String> ATTR_MESSAGING_DESTINATION = AttributeKey.stringKey("messaging.destination");
    /**
     * Span 属性键 {@code messaging.operation}。
     */
    public static final AttributeKey<String> ATTR_MESSAGING_OPERATION = AttributeKey.stringKey("messaging.operation");
    /**
     * Span 属性键 {@code db.system}。
     */
    public static final AttributeKey<String> ATTR_DB_SYSTEM = AttributeKey.stringKey("db.system");
    /**
     * Span 属性键 {@code db.statement}。
     */
    public static final AttributeKey<String> ATTR_DB_STATEMENT = AttributeKey.stringKey("db.statement");

    /**
     * 按观测作用域缓存 OpenTelemetry Tracer。
     */
    private static final AtomicReference<Tracer> TRACER_CACHE = new AtomicReference<>();
    /**
     * 按观测作用域缓存 OpenTelemetry Meter。
     */
    private static final AtomicReference<Meter> METER_CACHE = new AtomicReference<>();
    /**
     * 当前进程是否能使用 OpenTelemetry API。
     */
    private static volatile boolean available = false;

    /**
     * 限制调用方直接创建 <code>Ddd4jOtel</code> 实例。
     */
    private Ddd4jOtel() {
    }

    /**
     * 获取或懒加载 Tracer。
     *
     * @return OpenTelemetry Tracer（若 OTel 未就绪则返回 noop Tracer）
     */
    public static Tracer tracer() {
        Tracer cached = TRACER_CACHE.get();
        if (Objects.nonNull(cached)) {
            return cached;
        }
        try {
            OpenTelemetry otel = GlobalOpenTelemetry.get();
            if (Objects.isNull(otel) || otel == io.opentelemetry.api.OpenTelemetry.noop()) {
                available = false;
                return io.opentelemetry.api.OpenTelemetry.noop().getTracer(TRACER_NAME);
            }
            Tracer tracer = otel.getTracer(TRACER_NAME);
            TRACER_CACHE.set(tracer);
            available = true;
            return tracer;
        } catch (Throwable t) {
            available = false;
            return io.opentelemetry.api.OpenTelemetry.noop().getTracer(TRACER_NAME);
        }
    }

    /**
     * 获取或懒加载 Meter。
     *
     * <p>扩展只声明指标语义和记录点；导出器、Collector 及部署配置由应用负责提供。
     *
     * @return OpenTelemetry Meter（未配置 OTel 时为 noop Meter）
     */
    public static Meter meter() {
        Meter cached = METER_CACHE.get();
        if (Objects.nonNull(cached)) {
            return cached;
        }
        try {
            Meter meter = GlobalOpenTelemetry.get().getMeter(METER_NAME);
            METER_CACHE.compareAndSet(null, meter);
            return METER_CACHE.get();
        } catch (Throwable t) {
            Meter meter = OpenTelemetry.noop().getMeter(METER_NAME);
            METER_CACHE.compareAndSet(null, meter);
            return METER_CACHE.get();
        }
    }

    /**
     * 检查 OpenTelemetry 是否就绪（未就绪时所有集成方法为 noop）。
     *
     * @return true 如果 OTel 已配置
     */
    public static boolean isAvailable() {
        if (Objects.nonNull(TRACER_CACHE.get())) {
            return available;
        }
        tracer();
        return available;
    }

    /**
     * 从当前 Span 提取业务上下文属性（tenant.id / user.id / login.id）。
     *
     * <p>调用此方法前应已开启 Span（{@code Span.current()}）。无 OTel 时 noop。
     *
     * @param span 目标 Span
     */
    public static void enrichWithBusinessContext(Span span) {
        if (Objects.isNull(span) || !span.getSpanContext().isValid()) {
            return;
        }
        AttributesBuilderHelper builder = new AttributesBuilderHelper();
        builder.readFromThreadContext();
        builder.applyTo(span);
    }

    /**
     * 直接构造 Attributes（用于 spanBuilder 的 setAllAttributes）。
     *
     * @return 包含业务上下文的 Attributes
     */
    public static Attributes businessContextAttributes() {
        AttributesBuilderHelper builder = new AttributesBuilderHelper();
        builder.readFromThreadContext();
        return builder.build();
    }

    /**
     * ThreadContext 属性桥接辅助类。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 4.0.0
     */
    static final class AttributesBuilderHelper {

        /**
         * 累积 OpenTelemetry 键值属性的原生构建器。
         */
        private final AttributesBuilder delegate = Attributes.builder();

        /**
         * 读取 DDD4J 当前线程中的跟踪相关属性。
         */
        void readFromThreadContext() {
            String tenantId = ThreadContext.get(ContextConstants.TENANT_ID);
            if (Objects.nonNull(tenantId)) {
                delegate.put(ATTR_TENANT_ID, tenantId);
            }
            try {
                AuthPrincipal principal = SubjectKit.getPrincipal();
                if (Objects.nonNull(principal)) {
                    if (Objects.nonNull(principal.getUserId())) {
                        delegate.put(ATTR_USER_ID, String.valueOf(principal.getUserId()));
                    }
                    if (Objects.nonNull(principal.getLoginId())) {
                        delegate.put(ATTR_LOGIN_ID, String.valueOf(principal.getLoginId()));
                    }
                    if (Objects.nonNull(principal.getUserCode())) {
                        delegate.put(ATTR_USER_CODE, String.valueOf(principal.getUserCode()));
                    }
                }
            } catch (Exception ignored) {
                // SubjectKit 可能未注册，忽略
            }
        }

        /**
         * 构造已收集的不可变 OpenTelemetry 属性集合。
         *
         * @return 可用于 Span 或指标的属性集合
         */
        Attributes build() {
            return delegate.build();
        }

        /**
         * 把已收集的跟踪属性应用到指定 Span。
         *
         * @param span 接收当前跟踪属性的 Span
         */
        void applyTo(Span span) {
            Attributes attrs = build();
            attrs.forEach((key, value) -> span.setAttribute((AttributeKey) key, value));
        }
    }
}
