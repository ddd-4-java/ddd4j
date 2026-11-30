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

import io.ddd4j.cache.subject.InMemorySubject;
import io.ddd4j.cache.subject.InMemorySubjectProvider;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.subject.SubjectProvider;

import java.util.Objects;

/**
 * 选择 Dropwizard 应用的主体提供器，缺省时使用共享内存实现。
 */
public final class DropwizardSubjectProviders {

    private DropwizardSubjectProviders() {
    }

    /**
     * 保留应用提供器，未配置时创建会发布主体事件的内存实现。
     *
     * @param provider 应用提供器，可为空
     * @param publisher 当前运行时的事件发布器
     * @return 运行时使用的主体提供器
     */
    public static SubjectProvider resolve(SubjectProvider provider, DomainEventPublisher publisher) {
        return Objects.nonNull(provider)
                ? provider
                : new InMemorySubjectProvider(new InMemorySubject(publisher::publish));
    }
}
