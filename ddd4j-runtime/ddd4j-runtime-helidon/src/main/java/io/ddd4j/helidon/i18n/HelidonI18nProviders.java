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
package io.ddd4j.helidon.i18n;

import io.ddd4j.core.i18n.I18nProvider;

import java.util.Objects;

/**
 * 选择 Helidon MP 应用的国际化提供器，缺省时使用共享实现。
 */
public final class HelidonI18nProviders {

    private HelidonI18nProviders() {
    }

    /**
     * 优先使用 CDI 扩展解析出的消息提供器。
     *
     * @param provider 应用消息提供器，可为空
     * @return 运行时使用的消息提供器
     */
    public static I18nProvider resolve(I18nProvider provider) {
        return Objects.nonNull(provider) ? provider : I18nProvider.DEFAULT;
    }
}
