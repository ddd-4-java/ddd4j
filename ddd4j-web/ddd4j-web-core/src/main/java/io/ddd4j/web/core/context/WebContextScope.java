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
package io.ddd4j.web.core.context;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.kit.lang.StrKit;
import org.slf4j.MDC;

import java.util.Map;
import java.util.Objects;

/**
 * 请求上下文作用域，关闭时恢复 ThreadContext 与 MDC 的进入前状态。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class WebContextScope implements AutoCloseable {

    /**
     * 常量值 {@code "request-id"}。
     */
    public static final String REQUEST_ID = "request-id";
    /**
     * 常量值 {@code "trace-id"}。
     */
    public static final String TRACE_ID = "trace-id";
    /**
     * 常量值 {@code "client-ip"}。
     */
    public static final String CLIENT_IP = "client-ip";
    /**
     * 常量值 {@code "http-method"}。
     */
    public static final String HTTP_METHOD = "http-method";
    /**
     * 常量值 {@code "http-path"}。
     */
    public static final String HTTP_PATH = "http-path";

    /**
     * 管理当前请求绑定的线程上下文及其恢复动作。
     */
    private final ThreadContext.Scope threadScope;
    /**
     * 进入请求作用域前保存的 SLF4J MDC 值。
     */
    private final Map<String, String> previousMdc;
    /**
     * 当前实例是否已关闭。
     */
    private boolean closed;

    /**
     * 保存原线程状态并为当前请求开启上下文作用域。
     *
     * @param context 当前框架调用所携带的请求上下文
     */
    private WebContextScope(WebRequestContext context) {
        WebRequestContext requestContext = Objects.requireNonNull(context, "context must not be null");
        this.threadScope = ThreadContext.open();
        this.previousMdc = MDC.getCopyOfContextMap();
        ThreadContext.unbindSubject();
        ThreadContext.put(ContextConstants.WEB_REQUEST, true);
        bind(requestContext);
    }

    /**
     * 将请求上下文绑定到当前线程，并返回可关闭作用域。
     *
     * @param context 请求上下文
     * @return 可关闭的请求作用域
     */
    public static WebContextScope open(WebRequestContext context) {
        return new WebContextScope(context);
    }

    /**
     * 结束当前组件持有的资源。
     *
     * <p>此实现调用 <code>threadScope.close()</code>。</p>
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        threadScope.close();
        if (Objects.isNull(previousMdc)) {
            MDC.clear();
        } else {
            MDC.setContextMap(previousMdc);
        }
        closed = true;
    }

    /**
     * 将请求身份、跟踪信息及网络元数据绑定到当前线程。
     *
     * @param context 当前框架调用所携带的请求上下文
     */
    private void bind(WebRequestContext context) {
        ThreadContext.put(REQUEST_ID, context.requestId());
        ThreadContext.put(TRACE_ID, context.traceId());
        ThreadContext.put(ContextConstants.TENANT_ID, context.tenantId());
        ThreadContext.put(ContextConstants.AUTHORIZATION, context.authorization());
        ThreadContext.put(ContextConstants.LOCALE, context.locale());
        ThreadContext.put(CLIENT_IP, context.clientIp());
        ThreadContext.put(HTTP_METHOD, context.method());
        ThreadContext.put(HTTP_PATH, context.path());
        putMdc(REQUEST_ID, context.requestId());
        putMdc(TRACE_ID, context.traceId());
        putMdc(ContextConstants.TENANT_ID, context.tenantId());
    }

    /**
     * 向当前日志 MDC 写入请求关联属性。
     *
     * @param key   当前写入的上下文键、幂等键或属性名
     * @param value 当前待写入或解析的值
     */
    private void putMdc(String key, String value) {
        if (StrKit.isNotBlank(value)) {
            MDC.put(key, value);
        } else {
            MDC.remove(key);
        }
    }
}
