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

import io.ddd4j.web.core.auth.AuthenticationMode;
import io.micronaut.context.annotation.ConfigurationProperties;
import lombok.Getter;
import lombok.Setter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Micronaut Web 适配配置。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@ConfigurationProperties("ddd4j.web")
public class Ddd4jMicronautWebConfiguration {

    /**
     * 跳过默认认证拦截的公开路径配置。
     */
    private List<String> publicPaths = new ArrayList<>(Arrays.asList(
            "/health", "/health/readiness", "/health/liveness"));
    /**
     * 未单独配置路径时采用的默认鉴权模式。
     */
    private AuthenticationMode defaultAuthenticationMode = AuthenticationMode.REQUIRED;
    /**
     * 是否允许用反向代理转发头解析客户端地址。
     */
    @Setter
    private boolean trustForwardedHeaders;
    /**
     * 是否给匹配路由启用幂等防护。
     */
    @Setter
    private boolean idempotencyEnabled = true;
    /**
     * 幂等检查查找的本地缓存注册名。
     */
    private String idempotencyCacheName = "ddd4j-web-idempotency";
    /**
     * 幂等条目在缓存中的存活时间配置。
     */
    private Duration idempotencyTtl = Duration.ofMinutes(5);

    // Micronaut 在 Lombok 之前分析配置元数据，因此 setter 必须显式存在于源码 AST 中。
    /**
     * 设置允许匿名访问的路径。
     *
     * @param publicPaths 公开路径列表
     */
    public void setPublicPaths(List<String> publicPaths) {
        this.publicPaths = new ArrayList<>(Objects.requireNonNull(publicPaths, "publicPaths must not be null"));
    }

    /**
     * 设置默认认证模式。
     *
     * @param defaultAuthenticationMode 默认认证模式
     */
    public void setDefaultAuthenticationMode(AuthenticationMode defaultAuthenticationMode) {
        this.defaultAuthenticationMode = Objects.requireNonNull(defaultAuthenticationMode,
                "defaultAuthenticationMode must not be null");
    }

    /**
     * 设置幂等缓存名称。
     *
     * @param idempotencyCacheName 缓存名称
     */
    public void setIdempotencyCacheName(String idempotencyCacheName) {
        this.idempotencyCacheName = Objects.requireNonNull(idempotencyCacheName,
                "idempotencyCacheName must not be null");
    }

    /**
     * 设置幂等记录有效期。
     *
     * @param idempotencyTtl 有效期
     */
    public void setIdempotencyTtl(Duration idempotencyTtl) {
        this.idempotencyTtl = Objects.requireNonNull(idempotencyTtl, "idempotencyTtl must not be null");
    }
}
