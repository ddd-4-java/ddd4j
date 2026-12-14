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

import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.subject.SubjectProvider;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

/**
 * 装配 Micronaut 的默认主体 Bean，允许应用按类型提供自己的实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Factory
class MicronautSubjectFactory {

    /**
     * 为未提供主体 Bean 的应用创建内存实现。
     *
     * @param context   请求主体的 Bean 查找入口
     * @param publisher 当前运行时的事件发布器
     * @return 与应用事件发布器关联的内存主体提供器
     */
    @Singleton
    @Requires(missingBeans = SubjectProvider.class)
    MicronautSubjectProvider subjectProvider(BeanContext context, DomainEventPublisher publisher) {
        return new MicronautSubjectProvider(context, publisher);
    }
}
