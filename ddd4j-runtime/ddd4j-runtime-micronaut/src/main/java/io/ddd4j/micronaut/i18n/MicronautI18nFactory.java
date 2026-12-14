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
package io.ddd4j.micronaut.i18n;

import io.ddd4j.core.i18n.I18nProvider;
import io.micronaut.context.MessageSource;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

import java.util.Optional;

/**
 * 装配 Micronaut 的默认消息 Bean，允许应用按类型提供自己的实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Factory
class MicronautI18nFactory {

    /**
     * 为未提供消息 Bean 的应用接入共享消息实现。
     *
     * @param messages 容器消息源，允许应用提供本地化消息
     * @return 优先查找容器消息，缺失时使用 DDD4J 资源包的提供器
     */
    @Singleton
    @Requires(missingBeans = I18nProvider.class)
    MicronautI18nProvider i18nProvider(Optional<MessageSource> messages) {
        return new MicronautI18nProvider(messages);
    }
}
