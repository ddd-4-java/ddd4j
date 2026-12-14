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
package io.ddd4j.dropwizard.i18n;

import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.SpiRegistrationScope;
import io.ddd4j.core.i18n.I18nProvider;

/**
 * 把 Dropwizard 入口选择的消息提供器纳入运行时的 SPI 生命周期。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class DropwizardI18nRegistration {

    /**
     * 国际化组件通过静态入口装配到 Dropwizard。
     */
    private DropwizardI18nRegistration() {
    }

    /**
     * 登记随运行时启停安装和恢复的消息提供器。
     *
     * @param scope    当前运行时的注册作用域
     * @param provider 入口传入的消息提供器
     */
    public static void register(SpiRegistrationScope scope, I18nProvider provider) {
        scope.register(SpiKeys.I18N_PROVIDER, I18nProvider.class, provider);
    }
}
