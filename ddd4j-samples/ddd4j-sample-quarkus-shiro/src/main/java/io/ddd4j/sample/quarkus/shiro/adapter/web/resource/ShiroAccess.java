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
package io.ddd4j.sample.quarkus.shiro.adapter.web.resource;

import io.ddd4j.core.api.R;
import io.ddd4j.core.util.SubjectKit;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

/**
 * 将当前主体的登录与授权检查映射为 JAX-RS 响应。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
final class ShiroAccess {

    private ShiroAccess() {
    }

    /**
     * 创建当前资源访问被拒时的异常。
     *
     * @param reason 访问被拒的说明
     * @return 携带 HTTP 403 响应的异常
     */
    private static WebApplicationException forbidden(String reason) {
        return new WebApplicationException(Response.status(Response.Status.FORBIDDEN)
                .entity(R.of(403, reason)).build());
    }

    /**
     * 检查当前请求是否已经认证。
     *
     * @throws WebApplicationException 当前请求尚未认证
     */
    static void requireLogin() {
        if (!SubjectKit.isLogin()) {
            throw new WebApplicationException(Response.status(Response.Status.UNAUTHORIZED)
                    .entity(R.of(401, "unauthenticated")).build());
        }
    }

    /**
     * 先认证，再检查指定角色。
     *
     * @param role 所需角色编码
     * @throws WebApplicationException 主体未认证或未通过授权检查
     */
    static void requireRole(String role) {
        requireLogin();
        if (!SubjectKit.hasRole(role)) {
            throw forbidden("role required: " + role);
        }
    }

    /**
     * 先认证，再检查指定操作权限。
     *
     * @param permission 所需操作权限编码
     * @throws WebApplicationException 主体未认证或未通过授权检查
     */
    static void requirePermission(String permission) {
        requireLogin();
        if (!SubjectKit.hasPermission(permission)) {
            throw forbidden("permission required: " + permission);
        }
    }

    /**
     * 要求当前主体同时具有指定角色和权限。
     *
     * @param role       所需角色编码
     * @param permission 所需操作权限编码
     * @throws WebApplicationException 主体未认证或未通过授权检查
     */
    static void requireRoleAndPermission(String role, String permission) {
        requireLogin();
        if (!SubjectKit.hasRole(role)) {
            throw forbidden("role required: " + role);
        }
        if (!SubjectKit.hasPermission(permission)) {
            throw forbidden("permission required: " + permission);
        }
    }
}
