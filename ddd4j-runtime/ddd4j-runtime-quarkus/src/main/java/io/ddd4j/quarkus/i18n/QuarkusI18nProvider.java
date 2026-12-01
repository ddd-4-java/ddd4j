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
package io.ddd4j.quarkus.i18n;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.i18n.ResourceBundleMessages;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Quarkus 实现的 i18n 提供者
 * <p>
 * 使用 Java 标准 {@link ResourceBundle} 加载 i18n 资源。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DefaultBean
@ApplicationScoped
public class QuarkusI18nProvider implements I18nProvider {

    /**
     * 使用请求语言读取资源并按同一语言格式化 printf 参数；后台调用使用 JVM 默认语言。
     *
     * @param key  消息 key
     * @param args 格式化参数
     * @return 本地化消息，资源缺失时原样返回消息键
     */
    @Override
    public String getMessage(String key, Object... args) {
        Locale locale = ThreadContext.get(ContextConstants.LOCALE, Locale.class).orElseGet(Locale::getDefault);
        return ResourceBundleMessages.find(key, locale, args).orElse(key);
    }
}
