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
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator;

import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator.Authentication;
import io.ddd4j.web.core.idempotency.WebIdempotencyLifecycle;

import java.util.Objects;
import java.util.Optional;

/**
 * 同步 Web 请求的上下文、认证与幂等事务边界。
 *
 * <p>该会话必须在创建它的线程关闭；响应式适配器应使用各自的上下文传播机制。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SynchronousWebRequestSession implements AutoCloseable {

    /**
     * 当前 HTTP 请求解析后用于跨层传递的上下文。
     */
    private final WebRequestContext requestContext;
    /**
     * 当前请求获得的 DDD4J 线程上下文作用域。
     */
    private final WebContextScope contextScope;
    /**
     * 当前请求取得的幂等处理作用域。
     */
    private final Optional<WebIdempotencyLifecycle.Scope> idempotencyScope;
    /**
     * 当前实例是否已关闭。
     */
    private boolean closed;

    /**
     * 保存同步请求的上下文以及结束时要清理的相关作用域。
     *
     * @param requestContext   当前 HTTP 请求已经解析的 DDD4J 上下文
     * @param contextScope     管理当前线程请求资源的作用域
     * @param idempotencyScope 当前请求获取的可选幂等作用域
     */
    private SynchronousWebRequestSession(WebRequestContext requestContext, WebContextScope contextScope,
                                         Optional<WebIdempotencyLifecycle.Scope> idempotencyScope) {
        this.requestContext = requestContext;
        this.contextScope = contextScope;
        this.idempotencyScope = idempotencyScope;
    }

    /**
     * 打开同步请求会话，完成上下文绑定、认证和幂等租约获取。
     *
     * @param requestContext       请求上下文
     * @param requestLifecycle     请求认证生命周期
     * @param idempotencyLifecycle 幂等生命周期；可为空
     * @param idempotencyKey       幂等键
     * @return 已打开的请求会话
     */
    public static SynchronousWebRequestSession open(WebRequestContext requestContext,
                                                    WebRequestLifecycle requestLifecycle,
                                                    WebIdempotencyLifecycle idempotencyLifecycle,
                                                    String idempotencyKey) {
        WebRequestContext context = Objects.requireNonNull(requestContext, "requestContext must not be null");
        WebRequestLifecycle lifecycle = Objects.requireNonNull(requestLifecycle,
                "requestLifecycle must not be null");
        WebContextScope contextScope = WebContextScope.open(context);
        try {
            Optional<Authentication> authentication = lifecycle.authenticate(context);
            authentication.ifPresent(result -> ThreadContext.bind(result.subject()));
            Optional<WebIdempotencyLifecycle.Scope> idempotencyScope = Objects.isNull(idempotencyLifecycle)
                    /**
                     * Optional.empty() 方法。
                     * @return 方法执行结果。
                     */
                    ? Optional.empty() : idempotencyLifecycle.open(context, idempotencyKey);
            return new SynchronousWebRequestSession(context, contextScope, idempotencyScope);
        } catch (RuntimeException exception) {
            contextScope.close();
            throw exception;
        }
    }

    /**
     * 返回请求上下文。
     *
     * @return 请求上下文
     */
    public WebRequestContext requestContext() {
        return requestContext;
    }

    /**
     * 完成请求处理并关闭会话。
     *
     * @param successful 业务处理是否成功
     */
    public void complete(boolean successful) {
        try {
            if (successful) {
                idempotencyScope.ifPresent(WebIdempotencyLifecycle.Scope::complete);
            }
        } finally {
            close();
        }
    }

    /**
     * 结束当前组件持有的资源。
     *
     * <p>此实现调用 <code>contextScope.close()</code>。</p>
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        try {
            idempotencyScope.ifPresent(WebIdempotencyLifecycle.Scope::close);
        } finally {
            contextScope.close();
            closed = true;
        }
    }
}
