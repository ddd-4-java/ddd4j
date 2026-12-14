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
package io.ddd4j.micronaut.health;

import io.ddd4j.core.health.ReadinessResult;
import io.ddd4j.core.health.RuntimeReadinessRegistry;
import io.micronaut.health.HealthStatus;
import io.micronaut.management.health.indicator.HealthResult;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 验证 <code>Ddd4jMicronautReadinessHealthIndicator</code> 在<code>shouldMapReadyAndUnavailableReports</code>等操作中的行为契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jMicronautReadinessHealthIndicatorTest {

    /**
     * 验证<code>ready.getStatus()</code> 等于 <code>HealthStatus.UP</code>，<code>((Map&lt;?, ?&gt;) ready.getDetails()).get("checks")</code> 等于 <code>1</code>，<code>unavailable.getDetails()</code> 等于 <code>Collections.singletonMap("checks", 2)</code>。
     */
    @Test
    void shouldMapReadyAndUnavailableReportsWithoutExposingFailureDetails() {
        RuntimeReadinessRegistry registry = new RuntimeReadinessRegistry()
                .register(() -> ReadinessResult.ready("database"));
        MicronautReadinessHealthIndicator healthIndicator =
                new MicronautReadinessHealthIndicator(registry);

        HealthResult ready = result(healthIndicator);

        assertEquals(HealthStatus.UP, ready.getStatus());
        assertEquals(1, ((Map<?, ?>) ready.getDetails()).get("checks"));

        registry.register(() -> ReadinessResult.unavailable("redis", "secret connection error"));
        HealthResult unavailable = result(healthIndicator);

        assertEquals(HealthStatus.DOWN, unavailable.getStatus());
        assertEquals(2, ((Map<?, ?>) unavailable.getDetails()).get("checks"));
        assertEquals(Collections.singletonMap("checks", 2), unavailable.getDetails());
    }

    /**
     * 通过 <code>result.get()</code> 取得当前测试需要的结果。
     *
     * @param healthIndicator 传给 <code>healthIndicator.getResult()</code> 的 <code>Ddd4jMicronautReadinessHealthIndicator</code> 输入
     * @return 当前测试使用的结果，取自 <code>result.get()</code>
     */
    private HealthResult result(MicronautReadinessHealthIndicator healthIndicator) {
        AtomicReference<HealthResult> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        healthIndicator.getResult().subscribe(new Subscriber<HealthResult>() {
            @Override
            public void onSubscribe(Subscription subscription) {
                subscription.request(1);
            }

            @Override
            public void onNext(HealthResult healthResult) {
                result.set(healthResult);
            }

            @Override
            public void onError(Throwable throwable) {
                error.set(throwable);
            }

            @Override
            public void onComplete() {
            }
        });
        assertNull(error.get());
        return result.get();
    }
}
