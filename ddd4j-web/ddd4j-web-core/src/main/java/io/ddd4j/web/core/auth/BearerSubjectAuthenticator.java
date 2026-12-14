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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.Contexts;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.core.subject.TokenScopedSubject;
import io.ddd4j.web.core.error.WebStatusException;

import java.util.Objects;
import java.util.Optional;

/**
 * 将标准 Bearer Token 委托给当前运行时注册的 Subject SPI。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class BearerSubjectAuthenticator {

    /**
     * 从 HTTP Authorization 头读取 Bearer 令牌的组件。
     */
    private final BearerTokenResolver tokenResolver;

    /**
     * 使用默认 {@link BearerTokenResolver} 构造认证器。
     */
    public BearerSubjectAuthenticator() {
        this(new BearerTokenResolver());
    }

    /**
     * 使用指定的 Bearer Token 解析器构造认证器。
     *
     * @param tokenResolver Bearer Token 解析器，不可为 {@code null}
     */
    public BearerSubjectAuthenticator(BearerTokenResolver tokenResolver) {
        this.tokenResolver = Objects.requireNonNull(tokenResolver, "tokenResolver must not be null");
    }

    /**
     * 认证 {@code Authorization} 头并返回认证主体。
     *
     * @param authorization 原始 Authorization 头值
     * @return 认证通过的主体
     * @throws WebStatusException 缺少 Bearer Token、Subject SPI 不可用或令牌无效时抛出
     */
    public AuthPrincipal authenticate(String authorization) {
        return authenticateSubject(authorization).principal();
    }

    /**
     * 认证 {@code Authorization} 头并返回完整认证结果。
     *
     * @param authorization 原始 Authorization 头值
     * @return 包含令牌、主体与 Subject SPI 的认证结果
     * @throws WebStatusException 缺少 Bearer Token、Subject SPI 不可用或令牌无效时抛出
     */
    public Authentication authenticateSubject(String authorization) {
        String token = tokenResolver.resolve(authorization)
                .orElseThrow(() -> new WebStatusException(401, "Bearer token is required"));
        return authenticateToken(token);
    }

    /**
     * 解析 Authorization 头，并验证解析出的 Bearer Token。
     *
     * @param authorization 原始 Authorization 头值
     * @return 认证结果。如果未解析出 Bearer Token，返回 {@link Optional#empty()}
     * @throws WebStatusException 已解析出令牌且 Subject SPI 不可用，或令牌无效或过期时抛出
     */
    public Optional<Authentication> authenticateOptional(String authorization) {
        return tokenResolver.resolve(authorization).map(this::authenticateToken);
    }

    /**
     * 校验 Bearer 令牌并解析当前请求主体。
     *
     * @param token 从 Authorization 读取的 Bearer 访问令牌
     * @return 令牌有效时的认证结果
     */
    private Authentication authenticateToken(String token) {
        SubjectProvider provider = Contexts.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class)
                .orElseThrow(() -> new WebStatusException(401, "Subject provider is unavailable"));
        Subject subject = provider.getSubject();
        if (Objects.isNull(subject)) {
            throw new WebStatusException(401, "Subject is unavailable");
        }
        AuthPrincipal principal = subject.verify(token);
        if (Objects.isNull(principal)) {
            throw new WebStatusException(401, "Bearer token is invalid or expired");
        }
        Subject requestSubject = subject instanceof TokenScopedSubject ? ((TokenScopedSubject) subject).forToken(token) : subject;
        return new Authentication(token, principal, requestSubject);
    }

    /**
     * 认证结果：令牌、认证主体与签发该主体的 Subject SPI。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public final static class Authentication {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 已从当前请求读出并校验的认证令牌。
         */
        private final String token;

        /**
         * 当前请求认证后的业务主体信息。
         */
        private final AuthPrincipal principal;

        /**
         * 当前请求所绑定的主体操作入口。
         */
        private final Subject subject;

        /**
         * 构造认证结果。
         *
         * @param token     通过校验的 Bearer Token
         * @param principal 认证通过的主体
         * @param subject   完成校验的 Subject SPI
         */
        @JsonCreator()
        public Authentication(@JsonProperty("token") String token, @JsonProperty("principal") AuthPrincipal principal, @JsonProperty("subject") Subject subject) {
            this.token = token;
            this.principal = principal;
            this.subject = subject;
        }

        /**
         * 获取通过校验的 Bearer Token。
         *
         * @return 令牌值
         */
        public String getToken() {
            return token;
        }

        /**
         * 获取认证通过的主体。
         *
         * @return 认证主体
         */
        public AuthPrincipal getPrincipal() {
            return principal;
        }

        /**
         * 获取完成校验的 Subject SPI。
         *
         * @return Subject 实例
         */
        public Subject getSubject() {
            return subject;
        }

        /**
         * 返回身份令牌。
         *
         * @return 身份令牌
         */
        @JsonProperty("token")
        public String token() {
            return token;
        }

        /**
         * 返回认证主体。
         *
         * @return 认证主体
         */
        @JsonProperty("principal")
        public AuthPrincipal principal() {
            return principal;
        }

        /**
         * 返回Subject 实例。
         *
         * @return Subject 实例
         */
        @JsonProperty("subject")
        public Subject subject() {
            return subject;
        }

        /**
         * 根据<code>token</code>、<code>principal</code>、<code>subject</code>比较对象的值是否相等。
         *
         * <p>只比较运行时类型相同的对象。</p>
         *
         * @param obj 用来比较或转换的输入对象
         * @return 对象满足此实现的相等条件时为真
         */
        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (Objects.isNull(obj) || getClass() != obj.getClass()) {
                return false;
            }
            Authentication other = (Authentication) obj;
            return Objects.equals(this.token, other.token) && Objects.equals(this.principal, other.principal) && Objects.equals(this.subject, other.subject);
        }

        /**
         * 计算与对象相等条件一致的哈希值。
         *
         * @return 由参与相等比较的状态计算出的哈希值
         */
        @Override
        public int hashCode() {
            int result = 0;
            result = 31 * result + Objects.hashCode(token);
            result = 31 * result + Objects.hashCode(principal);
            result = 31 * result + Objects.hashCode(subject);
            return result;
        }

        /**
         * 生成用于调试和日志的对象描述，包含<code>token</code>、<code>principal</code>、<code>subject</code>。
         *
         * @return 表示当前对象状态的字符串
         */
        @Override
        public String toString() {
            return "Authentication[token=" + token + ", principal=" + principal + ", subject=" + subject + "]";
        }
    }
}
