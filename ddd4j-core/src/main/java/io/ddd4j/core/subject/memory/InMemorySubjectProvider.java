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
package io.ddd4j.core.subject.memory;

import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;

import java.util.Objects;

/**
 * 基于 {@link InMemorySubject} 的内存版 {@link SubjectProvider}。
 *
 * <p>Web 请求优先使用已绑定的主体，匿名请求拥有独立的会话视图。后台调用沿用原内存后端。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
public class InMemorySubjectProvider implements SubjectProvider {

    /**
     * 返回给调用方的内存认证主体适配器。
     */
    private final InMemorySubject subject;

    /**
     * 创建共享内存主体提供者。
     *
     * @param subject 共享主体实例
     */
    public InMemorySubjectProvider(InMemorySubject subject) {
        this.subject = Objects.requireNonNull(subject, "subject must not be null");
    }

    /**
     * 取得当前请求使用的认证主体接口。
     *
     * @return 本次调用使用的认证主体接口
     */
    @Override
    public Subject getSubject() {
        Subject current = ThreadContext.getSubject();
        if (Objects.nonNull(current)) {
            return current;
        }
        if (ThreadContext.get(ContextConstants.WEB_REQUEST, Boolean.class).orElse(false)) {
            Subject anonymous = subject.forToken(null);
            ThreadContext.bind(anonymous);
            return anonymous;
        }
        return subject;
    }

    /**
     * 取得当前请求使用的认证主体接口。
     *
     * @param realm 账号体系标识（如 sa-token 的 "admin"/"user"）
     * @return 本次调用使用的认证主体接口
     */
    @Override
    public Subject getSubject(String realm) {
        return getSubject();
    }
}
