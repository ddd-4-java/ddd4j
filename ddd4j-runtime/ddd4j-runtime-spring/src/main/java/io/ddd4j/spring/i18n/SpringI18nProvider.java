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
package io.ddd4j.spring.i18n;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.i18n.ResourceBundleMessages;
import lombok.extern.slf4j.Slf4j;
import org.springframework.extension.context.NestedMessageSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Objects;


/**
 * Spring 实现的国际化提供者
 * <p>
 * 基于 Spring MessageSource 实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
@Component
public class SpringI18nProvider implements I18nProvider {

    /**
     * 当前应用的 Spring 消息源。
     */
    private final MessageSource messageSource;

    /**
     * 创建使用嵌套消息源的国际化提供者。
     *
     * @param messageSource 嵌套消息源
     */
    public SpringI18nProvider(NestedMessageSource messageSource) {
        this((MessageSource) messageSource);
    }

    /**
     * 使用当前应用提供的消息源，支持标准 Spring 以及 Easy4J 的消息资源。
     *
     * @param messageSource 应用消息源
     */
    public SpringI18nProvider(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    /**
     * 优先使用应用的 Easy4J 嵌套消息源，否则使用 Spring 上下文的标准消息源。
     *
     * @param context 当前应用上下文
     */
    @Autowired
    public SpringI18nProvider(ApplicationContext context) {
        NestedMessageSource nested = context.getBeanProvider(NestedMessageSource.class).getIfAvailable();
        this.messageSource = Objects.nonNull(nested) ? nested : context;
    }

    /**
     * 使用当前线程的 Locale 解析国际化消息。
     *
     * @param key  消息代码
     * @param args 消息占位符参数
     * @return 当前 Locale 对应的消息文本
     */
    @Override
    public String getMessage(String key, Object... args) {
        if (Objects.isNull(key)) {
            return null;
        }
        Locale locale = ThreadContext.get(ContextConstants.LOCALE, Locale.class).orElseGet(LocaleContextHolder::getLocale);
        return ResourceBundleMessages.find(key, locale, args)
                .orElseGet(() -> java.util.Optional.ofNullable(messageSource.getMessage(key, args, null, locale)).orElse(key));
    }
}
