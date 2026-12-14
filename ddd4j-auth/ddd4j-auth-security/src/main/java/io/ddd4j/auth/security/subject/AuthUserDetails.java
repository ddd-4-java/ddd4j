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
package io.ddd4j.auth.security.subject;

import io.ddd4j.core.auth.AuthPrincipal;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.util.Collection;
import java.util.Objects;

/**
 * Spring Security UserDetails carrying the framework-neutral ddd4j principal.
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class AuthUserDetails extends User {

    /**
     * 框架无关的认证主体。
     */
    private final AuthPrincipal authPrincipal;

    /**
     * 使用认证主体及 Spring Security 账号属性创建用户详情。
     *
     * @param username      用户名
     * @param password      密码
     * @param enabled       账号是否启用
     * @param authorities   已授予权限
     * @param authPrincipal ddd4j 认证主体
     */
    public AuthUserDetails(String username,
                           String password,
                           boolean enabled,
                           Collection<? extends GrantedAuthority> authorities,
                           AuthPrincipal authPrincipal) {
        super(username, password, enabled, true, true, true, authorities);
        this.authPrincipal = Objects.requireNonNull(authPrincipal, "authPrincipal must not be null");
    }

    /**
     * 获取框架无关的认证主体。
     *
     * @return ddd4j 认证主体
     */
    public AuthPrincipal getAuthPrincipal() {
        return authPrincipal;
    }
}
