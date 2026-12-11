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
package io.ddd4j.helidon;

import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * 验证 <code>Ddd4jHelidonConfig</code> 在<code>value</code>、<code>constructor</code>等操作中的行为契约。
 */
@ExtendWith(MockitoExtension.class)
class Ddd4jHelidonConfigTest {

    /**
     * 用于隔离 <code>Config</code> 调用并记录交互的测试替身。
     */
    @Mock
    private Config config;

    /** 未配置时不启动投影，显式开启时根据当前配置源决定是否装配。 */
    @Test
    void projectionRequiresExplicitOptIn() {
        when(config.getOptionalValue("ddd4j.cqrs.projection.enabled", Boolean.class))
                .thenReturn(Optional.empty()).thenReturn(Optional.of(true));
        Ddd4jHelidonConfig settings = new Ddd4jHelidonConfig(config);

        assertFalse(settings.projectionEnabled());
        assertTrue(settings.projectionEnabled());
    }

    /**
     * 验证<code>ddd4jConfig.value("ddd4j.test", String.class)</code> 等于 <code>Optional.of("configured")</code>。
     */
    @Test
    void valueReturnsConfiguredValue() {
        when(config.getOptionalValue("ddd4j.test", String.class))
                .thenReturn(Optional.of("configured"));

        Ddd4jHelidonConfig ddd4jConfig = new Ddd4jHelidonConfig(config);

        assertEquals(Optional.of("configured"), ddd4jConfig.value("ddd4j.test", String.class));
    }

    /**
     * 验证<code>ddd4jConfig.value("missing", Integer.class)</code> 等于 <code>Optional.empty()</code>。
     */
    @Test
    void valueReturnsEmptyWhenAbsent() {
        when(config.getOptionalValue("missing", Integer.class))
                .thenReturn(Optional.empty());

        Ddd4jHelidonConfig ddd4jConfig = new Ddd4jHelidonConfig(config);

        assertEquals(Optional.empty(), ddd4jConfig.value("missing", Integer.class));
    }

    /**
     * 验证被测调用 抛出 <code>NullPointerException.class</code>。
     */
    @Test
    void constructorRejectsNullConfig() {
        assertThrows(NullPointerException.class, () -> new Ddd4jHelidonConfig(null));
    }
}
