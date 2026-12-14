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
package io.ddd4j.dropwizard.subject;

import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 按请求选择 Dropwizard 的认证主体。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class DropwizardSubjectProvider implements SubjectProvider {

    /**
     * 启动入口显式绑定的主体查找器。
     */
    private final Supplier<Subject> backend;

    /**
     * 创建 Dropwizard 的请求主体提供者。
     *
     * @param backend 运行时绑定的主体查找器
     */
    public DropwizardSubjectProvider(Supplier<Subject> backend) {
        this.backend = Objects.requireNonNull(backend, "backend");
    }

    /**
     * 优先返回当前请求已认证的主体，其次解析运行时配置的后端。
     *
     * @return 用于本次调用的主体
     */
    @Override
    public Subject getSubject() {
        Subject current = ThreadContext.getSubject();
        if (Objects.nonNull(current)) {
            return current;
        }
        return backend.get();
    }
}
