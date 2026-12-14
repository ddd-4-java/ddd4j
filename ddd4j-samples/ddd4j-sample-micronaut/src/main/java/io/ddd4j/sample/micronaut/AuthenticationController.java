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
package io.ddd4j.sample.micronaut;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.core.api.R;
import io.ddd4j.core.auth.AuthRequest;
import io.ddd4j.core.subject.SubjectProvider;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Post;

import java.util.Objects;

/**
 * 本地 Bearer 获取入口，演示 HTTP Bearer 到 Subject SPI 的桥接。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Controller("/api/auth")
public class AuthenticationController {

    /**
     * 根据当前调用范围提供认证主体的组件。
     */
    private final SubjectProvider subjectProvider;

    /**
     * 绑定当前示例使用的认证组件。
     *
     * @param subjectProvider 主体访问端口
     */
    public AuthenticationController(SubjectProvider subjectProvider) {
        this.subjectProvider = Objects.requireNonNull(subjectProvider, "subjectProvider must not be null");
    }

    /**
     * 为指定演示账号签发登录令牌。
     *
     * @param userId 演示用户标识
     * @return 登录令牌响应
     */
    @Post("/tokens/{userId}")
    public R<TokenResponse> issueToken(String userId) {
        String token = subjectProvider.getSubject().login(AuthRequest.of(userId));
        return R.ok(new TokenResponse(token));
    }

    /**
     * 登录令牌响应。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public final static class TokenResponse {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 当前示例签发或返回客户端的会话令牌。
         */
        private final String token;

        /**
         * 将已签发的会话令牌包装为登录响应。
         *
         * @param token 登录令牌
         */
        @JsonCreator()
        public TokenResponse(@JsonProperty("token") String token) {
            this.token = token;
        }

        /**
         * 获取登录令牌。
         *
         * @return 登录令牌
         */
        @JsonProperty("token")
        public String token() {
            return token;
        }

        /**
         * 根据<code>token</code>比较对象的值是否相等。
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
            TokenResponse other = (TokenResponse) obj;
            return Objects.equals(this.token, other.token);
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
            return result;
        }

        /**
         * 生成用于调试和日志的对象描述，包含<code>token</code>。
         *
         * @return 表示当前对象状态的字符串
         */
        @Override
        public String toString() {
            return "TokenResponse[token=" + token + "]";
        }
    }
}
