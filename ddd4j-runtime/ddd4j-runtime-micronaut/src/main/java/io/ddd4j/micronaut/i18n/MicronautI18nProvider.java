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

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.i18n.ResourceBundleMessages;
import io.micronaut.context.MessageSource;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * 优先读取标准资源包，未命中时使用 Micronaut 的应用消息源。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MicronautI18nProvider implements I18nProvider {

    /**
     * 容器中可选的原生消息源。
     */
    private final Optional<MessageSource> messages;

    /**
     * 将国际化消息查询委托给宿主消息源。
     *
     * @param messages 应用容器提供的消息源
     */
    public MicronautI18nProvider(Optional<MessageSource> messages) {
        this.messages = messages;
    }

    /**
     * 按当前请求语言解析资源包或应用消息，缺少翻译时返回原键。
     *
     * @param key  消息键
     * @param args 格式化参数
     * @return 本地化消息
     */
    @Override
    public String getMessage(String key, Object... args) {
        if (Objects.isNull(key)) {
            return null;
        }
        Locale locale = ThreadContext.get(ContextConstants.LOCALE, Locale.class).orElseGet(Locale::getDefault);
        return ResourceBundleMessages.find(key, locale, args)
                .or(() -> messages.flatMap(source -> Objects.isNull(args) || args.length == 0
                        ? source.getMessage(key, locale) : source.getMessage(key, locale, args)))
                .orElse(key);
    }
}
