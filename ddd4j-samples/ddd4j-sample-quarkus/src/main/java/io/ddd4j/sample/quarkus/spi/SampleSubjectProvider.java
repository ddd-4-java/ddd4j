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
package io.ddd4j.sample.quarkus.spi;

import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.auth.AuthRequest;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.core.subject.memory.InMemorySubject;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.extern.slf4j.Slf4j;


/**
 * Development Subject provider used to demonstrate the generic Bearer bridge.
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
@ApplicationScoped
public class SampleSubjectProvider implements SubjectProvider {

    /**
     * 当前运行认证逻辑使用的原生主体。
     */
    private final InMemorySubject subject;
    /**
     * 当前示例签发或返回客户端的会话令牌。
     */
    private final String token;

    /**
     * 创建演示用主体并完成登录。
     */
    public SampleSubjectProvider() {
        subject = new InMemorySubject(event -> log.debug("Authentication event: {}", event));
        token = subject.login(AuthRequest.of("sample-user").setPrincipal(new AuthPrincipal()
                .setLoginId("sample-user")
                .setUserId("sample-user")
                .setPerms(new java.util.HashSet<>(java.util.Arrays.asList("order:read", "order:write")))));
    }

    /**
     * 取得当前请求使用的认证主体接口。
     *
     * @return 本次调用使用的认证主体接口
     */
    @Override
    public Subject getSubject() {
        return subject;
    }

    /**
     * 获取演示主体的登录令牌。
     *
     * @return 演示主体的登录令牌
     */
    public String token() {
        return token;
    }
}
