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
package io.ddd4j.web.helidon;

import io.ddd4j.web.core.context.SynchronousWebRequestSession;
import io.ddd4j.web.core.context.WebHeaders;
import io.ddd4j.web.core.context.WebRequestContext;
import javax.annotation.Priority;
import javax.ws.rs.Priorities;
import javax.ws.rs.container.ContainerRequestContext;
import javax.ws.rs.container.ContainerResponseContext;
import javax.ws.rs.container.ContainerResponseFilter;
import javax.ws.rs.ext.Provider;

/**
 * 回传请求标识，并按响应状态提交或释放幂等请求会话。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Provider
@Priority(Priorities.USER)
public final class Ddd4jHelidonResponseFilter implements ContainerResponseFilter {

    /**
     * 写入响应关联头，并完成 Helidon 请求跟踪与作用域清理。
     *
     * @param request  当前进入调用链的 HTTP 请求
     * @param response 当前准备写出的 HTTP 响应
     */
    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) {
        Object contextValue = request.getProperty(Ddd4jHelidonRequestFilter.CONTEXT_PROPERTY);
        if (contextValue instanceof WebRequestContext) {
            WebRequestContext context = (WebRequestContext) contextValue;
            response.getHeaders().putSingle(WebHeaders.REQUEST_ID, context.requestId());
            response.getHeaders().putSingle(WebHeaders.TRACE_ID, context.traceId());
        }
        Object sessionValue = request.getProperty(Ddd4jHelidonRequestFilter.SESSION_PROPERTY);
        if (sessionValue instanceof SynchronousWebRequestSession) {
            SynchronousWebRequestSession session = (SynchronousWebRequestSession) sessionValue;
            session.complete(response.getStatus() < 400);
        }
        // Helidon MP 1 的 Jersey 属性代理不支持 removeProperty；请求结束时代理释放这些属性。
    }
}
