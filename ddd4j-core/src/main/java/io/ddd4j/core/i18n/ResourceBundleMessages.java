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
package io.ddd4j.core.i18n;

import java.util.*;

/**
 * 七种运行时共用的 i18n/messages 资源读取和 printf 参数格式化规则。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class ResourceBundleMessages {

    /**
     * 通过静态入口查找资源包中的消息。
     */
    private ResourceBundleMessages() {
    }

    /**
     * 使用相同语言查找资源并格式化参数，缺失的资源交由运行时选择回退方式。
     *
     * @param key    消息键
     * @param locale 请求或容器选择的语言
     * @param args   printf 格式参数
     * @return 已格式化的消息，资源缺失时为空
     */
    public static Optional<String> find(String key, Locale locale, Object... args) {
        if (Objects.isNull(key)) {
            return Optional.empty();
        }
        try {
            String pattern = ResourceBundle.getBundle("i18n/messages", locale).getString(key);
            return Optional.of(Objects.isNull(args) || args.length == 0 ? pattern : String.format(locale, pattern, args));
        } catch (MissingResourceException missing) {
            return Optional.empty();
        }
    }
}
