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
package io.ddd4j.quarkus;

import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.core.util.I18nKit;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.quarkus.context.DddContextInitializer;
import jakarta.annotation.PreDestroy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 验证 Quarkus 重复发送生命周期事件时仍能归还全局服务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class DddInitializerLifecycleTest {

    /**
     * 启动通知可重复，首次启动前的提供器必须在停止时恢复。
     */
    @Test
    void restoresOriginalProvidersAfterRepeatedStart() {
        SubjectProvider beforeSubject = SubjectKit.subjectProvider;
        I18nProvider beforeI18n = I18nKit.getProvider();
        DddInitializer initializer = new DddInitializer();
        initializer.subjectProvider = mock(SubjectProvider.class);
        initializer.i18nProvider = mock(I18nProvider.class);
        try {
            initializer.onStart(null);
            initializer.onStart(null);
            assertSame(initializer.subjectProvider, SubjectKit.subjectProvider);
            assertSame(initializer.i18nProvider, I18nKit.getProvider());
            initializer.onStop(null);
            initializer.onStop(null);
            assertSame(beforeSubject, SubjectKit.subjectProvider);
            assertSame(beforeI18n, I18nKit.getProvider());
        } finally {
            SubjectKit.register(beforeSubject);
            I18nKit.register(beforeI18n);
        }
    }

    /**
     * CDI 容器销毁时也必须能找到两个清理回调。
     *
     * @throws NoSuchMethodException 生命周期回调缺失
     */
    @Test
    void registersBothCdiDestructionCallbacks() throws NoSuchMethodException {
        assertTrue(DddInitializer.class.getDeclaredMethod("restoreProviders").isAnnotationPresent(PreDestroy.class));
        assertTrue(DddContextInitializer.class.getDeclaredMethod("closeRuntime").isAnnotationPresent(PreDestroy.class));
    }
}
