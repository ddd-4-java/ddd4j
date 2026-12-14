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
package io.ddd4j.vertx;


import io.ddd4j.vertx.subject.VertxSubjectProvider;
import io.ddd4j.vertx.i18n.VertxI18nProvider;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.runtime.testkit.AbstractRuntimeContractTest;
import io.ddd4j.runtime.testkit.RuntimeContract;
import io.ddd4j.runtime.testkit.RuntimeContractAdapter;
import io.ddd4j.runtime.testkit.RuntimeFixtures;
import io.vertx.core.Vertx;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 实现 <code>AbstractRuntimeContractTest</code>，供测试调用 <code>createRuntime()</code> 并观察结果。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jVertxRuntimeTest extends AbstractRuntimeContractTest {

    /**
     * 便捷工厂注册默认实现，关闭时恢复先前状态。
     */
    @Test
    void convenienceFactoryRegistersDefaultsAndRestoresThemOnClose() {
        Vertx vertx = Vertx.vertx();
        Optional<SubjectProvider> previousSubject = BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class);
        Optional<I18nProvider> previousI18n = BaseContext.get(SpiKeys.I18N_PROVIDER, I18nProvider.class);
        try (Ddd4jVertxRuntime runtime = Ddd4jVertxRuntime.create(vertx, Collections.emptyList())) {
            runtime.start();
            RuntimeFixtures.assertRequestProviders(BaseContext.get(SpiKeys.I18N_PROVIDER, I18nProvider.class).orElseThrow(AssertionError::new),
                    BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).orElseThrow(AssertionError::new));
            assertInstanceOf(VertxSubjectProvider.class,
                    BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).orElseThrow(AssertionError::new));
            assertInstanceOf(VertxI18nProvider.class, BaseContext.get(SpiKeys.I18N_PROVIDER, I18nProvider.class).orElseThrow(AssertionError::new));
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().join();
        }
        assertEquals(previousSubject, BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class));
        assertEquals(previousI18n, BaseContext.get(SpiKeys.I18N_PROVIDER, I18nProvider.class));
    }

    /**
     * 为契约测试构造当前框架的运行实例。
     *
     * <p>测试夹具会调用 <code>Vertx.vertx()</code>、<code>fixtures.publisher()</code>。</p>
     *
     * @return 待验证的运行时适配器
     */
    @Override
    protected RuntimeContract createRuntime() {
        RuntimeFixtures fixtures = new RuntimeFixtures();
        Vertx vertx = Vertx.vertx();
        Ddd4jVertxRuntime runtime = new Ddd4jVertxRuntime(vertx, fixtures.publisher(), fixtures.subjectProvider(),
                fixtures.i18nProvider(), fixtures.commandBus(), fixtures.readinessContributors());
        return new RuntimeContractAdapter(runtime::start, () -> {
            runtime.close();
            vertx.close().toCompletionStage().toCompletableFuture().join();
        }, fixtures.services(), () -> runtime.readiness().readiness());
    }
}
