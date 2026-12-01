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

import io.ddd4j.web.core.auth.AuthenticationMode;
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator;
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator.Authentication;
import io.ddd4j.web.core.auth.WebAccessPolicy;

import java.util.Objects;
import java.util.Optional;

/**
 * 在具体 Web 框架之外统一执行访问策略与 Subject 认证。
 */
public final class WebRequestLifecycle {

    /** \u89e3\u6790\u5e76\u9a8c\u8bc1\u5f53\u524d\u8bf7\u6c42\u4e3b\u4f53\u7684\u8ba4\u8bc1\u7ec4\u4ef6\u3002 */
    private final BearerSubjectAuthenticator authenticator;
    /** \u9009\u62e9\u4e0d\u540c\u8bf7\u6c42\u8def\u5f84\u9274\u6743\u6a21\u5f0f\u7684\u8bbf\u95ee\u7b56\u7565\u3002 */
    private final WebAccessPolicy accessPolicy;

    /**
     * 创建请求认证生命周期。
     *
     * @param authenticator Bearer 主体认证器
     * @param accessPolicy 访问策略
     */
    public WebRequestLifecycle(BearerSubjectAuthenticator authenticator, WebAccessPolicy accessPolicy) {
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator must not be null");
        this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy must not be null");
    }

    /**
     * 按访问策略认证请求。
     *
     * @param context 请求上下文
     * @return 认证结果；免认证时为空
     */
    public Optional<Authentication> authenticate(WebRequestContext context) {
        WebRequestContext requestContext = Objects.requireNonNull(context, "context must not be null");
        AuthenticationMode mode = Objects.requireNonNull(accessPolicy.authenticationMode(requestContext),
                "access policy must return an authentication mode");
        if (mode == AuthenticationMode.DISABLED) {
            return Optional.empty();
        } else if (mode == AuthenticationMode.OPTIONAL) {
            return authenticator.authenticateOptional(requestContext.authorization());
        } else if (mode == AuthenticationMode.REQUIRED) {
            return Optional.of(authenticator.authenticateSubject(requestContext.authorization()));
        }
        throw new IllegalStateException("Unknown authentication mode: " + mode);
    }

    /**
     * 在异步认证任务的实际执行线程上隔离请求属性，返回后恢复工作线程状态。
     *
     * @param context 待验证的请求
     * @return 当前请求认证结果，公开入口可为空
     */
    public Optional<Authentication> authenticateInScope(WebRequestContext context) {
        try (WebContextScope ignored = WebContextScope.open(context)) {
            return authenticate(context);
        }
    }
}
