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

import io.ddd4j.web.core.auth.AuthenticationMode;
import lombok.Getter;
import lombok.Setter;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Helidon MP Web 配置，统一使用 {@code ddd4j.web.*} 配置命名空间。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public class Ddd4jHelidonWebConfiguration {

    /**
     * Helidon Web 访问相关配置前缀。
     */
    private static final String PREFIX = "ddd4j.web.";

    /**
     * 跳过默认认证拦截的公开路径配置。
     */
    private List<String> publicPaths = new ArrayList<>(Arrays.asList(
            "/health", "/health/**", "/metrics", "/openapi/**"));
    /**
     * 未单独配置路径时采用的默认鉴权模式。
     */
    private AuthenticationMode defaultAuthenticationMode = AuthenticationMode.REQUIRED;
    /**
     * 是否允许用反向代理转发头解析客户端地址。
     */
    private boolean trustForwardedHeaders;
    /**
     * 是否给匹配路由启用幂等防护。
     */
    private boolean idempotencyEnabled = true;
    /**
     * 幂等检查查找的本地缓存注册名。
     */
    private String idempotencyCacheName = "ddd4j-web-idempotency";
    /**
     * 幂等条目在缓存中的存活时间配置。
     */
    private Duration idempotencyTtl = Duration.ofMinutes(5);

    /**
     * 从当前 MicroProfile 配置加载 Web 属性。
     *
     * @return Web 配置
     */
    public static Ddd4jHelidonWebConfiguration load() {
        return from(ConfigProvider.getConfig());
    }

    /**
     * 从指定配置源加载 Web 属性。
     *
     * @param config MicroProfile 配置源
     * @return Web 配置
     */
    public static Ddd4jHelidonWebConfiguration from(Config config) {
        Config source = Objects.requireNonNull(config, "config must not be null");
        Ddd4jHelidonWebConfiguration configuration = new Ddd4jHelidonWebConfiguration();
        source.getOptionalValue(PREFIX + "public-paths", String.class)
                .ifPresent(value -> configuration.setPublicPaths(
                        trimPublicPaths(Arrays.asList(value.split("\\s*,\\s*")))));
        source.getOptionalValue(PREFIX + "authentication-mode", String.class)
                .map(value -> AuthenticationMode.valueOf(value.toUpperCase(Locale.ROOT)))
                .ifPresent(configuration::setDefaultAuthenticationMode);
        source.getOptionalValue(PREFIX + "trust-forwarded-headers", Boolean.class)
                .ifPresent(configuration::setTrustForwardedHeaders);
        source.getOptionalValue(PREFIX + "idempotency.enabled", Boolean.class)
                .ifPresent(configuration::setIdempotencyEnabled);
        source.getOptionalValue(PREFIX + "idempotency.cache-name", String.class)
                .ifPresent(configuration::setIdempotencyCacheName);
        source.getOptionalValue(PREFIX + "idempotency.ttl", String.class)
                .map(Duration::parse)
                .ifPresent(configuration::setIdempotencyTtl);
        return configuration;
    }

    /**
     * 去除配置列表中每个公开路径两侧的空白，保留路径顺序和可修改列表语义。
     *
     * @param paths 由当前 MicroProfile Config 版本转换的路径列表
     * @return 去除首尾空白的路径列表
     */
    private static List<String> trimPublicPaths(List<String> paths) {
        List<String> result = new ArrayList<>(paths.size());
        for (String path : paths) {
            result.add(path.trim());
        }
        return result;
    }
}
