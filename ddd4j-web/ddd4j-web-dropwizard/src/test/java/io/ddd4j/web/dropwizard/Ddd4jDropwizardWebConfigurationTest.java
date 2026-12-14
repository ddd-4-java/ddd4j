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
package io.ddd4j.web.dropwizard;

import io.ddd4j.web.core.auth.AuthenticationMode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 校验 Dropwizard Web 配置的默认值和可配置项。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jDropwizardWebConfigurationTest {

    /**
     * 验证<code>cfg.getDefaultAuthenticationMode()</code> 等于 <code>AuthenticationMode.REQUIRED</code>，<code>cfg.isIdempotencyEnabled()</code>为真，<code>cfg.isTrustForwardedHeaders()</code>为假。
     */
    @Test
    void defaults() {
        Ddd4jDropwizardWebConfiguration cfg = new Ddd4jDropwizardWebConfiguration();
        assertEquals(Arrays.asList("/health", "/healthcheck/**"), cfg.getPublicPaths());
        assertEquals(AuthenticationMode.REQUIRED, cfg.getDefaultAuthenticationMode());
        assertTrue(cfg.isIdempotencyEnabled());
        assertEquals("ddd4j-web-idempotency", cfg.getIdempotencyCacheName());
        assertEquals(Duration.ofMinutes(5), cfg.getIdempotencyTtl());
        assertFalse(cfg.isTrustForwardedHeaders());
    }

    /**
     * 验证<code>cfg.getPublicPaths()</code> 等于 <code>Collections.singletonList("/api")</code>，<code>cfg.getDefaultAuthenticationMode()</code> 等于 <code>AuthenticationMode.OPTIONAL</code>，<code>cfg.isIdempotencyEnabled()</code>为假。
     */
    @Test
    void setters() {
        Ddd4jDropwizardWebConfiguration cfg = new Ddd4jDropwizardWebConfiguration();
        cfg.setPublicPaths(Collections.singletonList("/api"));
        assertEquals(Collections.singletonList("/api"), cfg.getPublicPaths());
        cfg.setDefaultAuthenticationMode(AuthenticationMode.OPTIONAL);
        assertEquals(AuthenticationMode.OPTIONAL, cfg.getDefaultAuthenticationMode());
        cfg.setIdempotencyCacheName("cache");
        assertEquals("cache", cfg.getIdempotencyCacheName());
        cfg.setIdempotencyTtl(Duration.ofSeconds(30));
        assertEquals(Duration.ofSeconds(30), cfg.getIdempotencyTtl());
        cfg.setTrustForwardedHeaders(true);
        assertTrue(cfg.isTrustForwardedHeaders());
        cfg.setIdempotencyEnabled(false);
        assertFalse(cfg.isIdempotencyEnabled());
    }
}
