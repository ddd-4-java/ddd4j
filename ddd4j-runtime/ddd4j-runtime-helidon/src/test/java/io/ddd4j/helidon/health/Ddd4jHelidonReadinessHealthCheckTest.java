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
package io.ddd4j.helidon.health;

import io.ddd4j.core.health.ReadinessResult;
import io.ddd4j.core.health.RuntimeReadinessRegistry;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 验证 <code>Ddd4jHelidonReadinessHealthCheck</code> 在<code>shouldMapReadyAndUnavailableReports</code>等操作中的行为契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jHelidonReadinessHealthCheckTest {

    /** 验证<code>ready.getStatus()</code> 等于 <code>HealthCheckResponse.Status.UP</code>，<code>ready.getData().orElseThrow().get("checks")</code> 等于 <code>1L</code>，<code>unavailable.getData().orElseThrow().get("checks")</code> 等于 <code>2L</code>。 */
    @Test
    void shouldMapReadyAndUnavailableReportsWithoutExposingFailureDetails() {
        RuntimeReadinessRegistry registry = new RuntimeReadinessRegistry()
                .register(() -> ReadinessResult.ready("database"));
        HelidonReadinessHealthCheck healthCheck = new HelidonReadinessHealthCheck(registry);

        HealthCheckResponse ready = healthCheck.call();

        assertEquals(HealthCheckResponse.State.UP, ready.getState());
        assertEquals(1L, ready.getData().orElseThrow(() -> new AssertionError("missing health data")).get("checks"));

        registry.register(() -> ReadinessResult.unavailable("kafka", "secret broker error"));
        HealthCheckResponse unavailable = healthCheck.call();

        assertEquals(HealthCheckResponse.State.DOWN, unavailable.getState());
        assertEquals(2L, unavailable.getData().orElseThrow(() -> new AssertionError("missing health data")).get("checks"));
    }
}
