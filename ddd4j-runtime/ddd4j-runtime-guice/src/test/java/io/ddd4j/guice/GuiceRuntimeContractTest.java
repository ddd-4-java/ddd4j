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
package io.ddd4j.guice;

import io.ddd4j.guice.module.GuiceDddModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import io.ddd4j.guice.context.GuiceContext;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.inject.Guice;
import com.google.inject.Injector;
import io.ddd4j.runtime.testkit.AbstractRuntimeContractTest;
import io.ddd4j.runtime.testkit.RuntimeContract;
import io.ddd4j.runtime.testkit.RuntimeContractAdapter;
import io.ddd4j.runtime.testkit.RuntimeFixtures;

/**
 * Guice 适配器的运行时启动、关闭及就绪契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class GuiceRuntimeContractTest extends AbstractRuntimeContractTest {

    /**
     * 旧运行时先关闭时，活动运行时仍能使用其 Injector 和属性。
     */
    @Test
    void closingOlderRuntimeKeepsCurrentInjectorAndAttributes() {
        Injector older = Guice.createInjector(GuiceDddModule.basic());
        try (Ddd4jGuiceRuntime olderRuntime = older.getInstance(Ddd4jGuiceRuntime.class)) {
            Injector current = Guice.createInjector(GuiceDddModule.basic());
            try (Ddd4jGuiceRuntime currentRuntime = current.getInstance(Ddd4jGuiceRuntime.class)) {
                Object attribute = new Object();
                GuiceContext.setAttribute("active-runtime", attribute);

                olderRuntime.close();

                assertTrue(GuiceContext.isInitialized(), "关闭旧运行时不能清空活动上下文");
                assertSame(current, GuiceContext.getInjector());
                assertSame(attribute, GuiceContext.getAttribute("active-runtime"));
            }
            assertFalse(GuiceContext.isInitialized());
            assertNull(GuiceContext.getAttribute("active-runtime"));
        }
    }

    /**
     * 为契约测试构造当前框架的运行实例。
     *
     * <p>测试夹具会调用 <code>Guice.createInjector(new GuiceRuntimeModule())</code>、<code>injector.getInstance(Ddd4jGuiceRuntime.class)</code>。</p>
     *
     * @return 待验证的运行时适配器
     */
    @Override
    protected RuntimeContract createRuntime() {
        Injector injector = Guice.createInjector(new GuiceDddModule());
        Ddd4jGuiceRuntime runtime = injector.getInstance(Ddd4jGuiceRuntime.class);
        return new RuntimeContractAdapter(runtime::start, runtime::close, new RuntimeFixtures().services(),
                () -> runtime.readiness().readiness());
    }
}
