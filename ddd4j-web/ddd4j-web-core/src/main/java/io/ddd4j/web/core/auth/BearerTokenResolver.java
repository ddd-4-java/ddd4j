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
package io.ddd4j.web.core.auth;

import io.ddd4j.kit.lang.StrKit;

import java.util.Optional;

/**
 * 只接受 RFC 6750 标准 Authorization Bearer 头。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class BearerTokenResolver {

    /**
     * Authorization 中使用的 Bearer 协议前缀。
     */
    private static final String PREFIX = "Bearer ";

    /**
     * 从标准 Authorization Bearer 请求头解析令牌。
     *
     * @param authorization Authorization 请求头
     * @return 非空 Bearer 令牌；格式不合法时为空
     */
    public Optional<String> resolve(String authorization) {
        if (StrKit.isBlank(authorization) || !authorization.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            return Optional.empty();
        }
        String token = authorization.substring(PREFIX.length()).trim();
        return StrKit.isBlank(token) ? Optional.empty() : Optional.of(token);
    }
}
