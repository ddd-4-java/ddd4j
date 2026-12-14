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
package io.ddd4j.micronaut.subject;

import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.core.subject.memory.InMemorySubject;
import io.ddd4j.core.subject.memory.InMemorySubjectProvider;
import io.micronaut.context.BeanContext;

import java.util.Objects;

/**
 * 按请求选择 Micronaut 的认证主体。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MicronautSubjectProvider implements SubjectProvider {

    /**
     * 默认启动入口创建的内存认证后端，为匿名请求分配独立主体。
     */
    private final InMemorySubjectProvider memory;
    /**
     * 在每次调用时解析应用绑定的主体，支持请求作用域。
     */
    private final BeanContext subjects;

    /**
     * 创建Micronaut 的请求主体提供者。
     *
     * @param subjects  应用容器的主体查找入口
     * @param publisher 默认内存主体的认证事件发布器
     */
    public MicronautSubjectProvider(BeanContext subjects, DomainEventPublisher publisher) {
        this.subjects = subjects;
        this.memory = new InMemorySubjectProvider(new InMemorySubject(publisher::publish));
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
        Subject configured = subjects.findBean(Subject.class).orElse(null);
        return Objects.nonNull(configured) ? configured : memory.getSubject();
    }
}
