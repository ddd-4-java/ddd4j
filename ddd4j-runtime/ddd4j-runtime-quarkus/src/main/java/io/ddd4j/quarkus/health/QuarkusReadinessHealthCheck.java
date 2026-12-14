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
package io.ddd4j.quarkus.health;

import io.ddd4j.core.health.ReadinessReport;
import io.ddd4j.core.health.RuntimeReadinessRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import java.util.Objects;

/**
 * 将 ddd4j 依赖就绪状态映射到 Quarkus SmallRye Readiness。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Readiness
@ApplicationScoped
public class QuarkusReadinessHealthCheck implements HealthCheck {

    /**
     * 汇总当前组件就绪状态的注册表。
     */
    private final RuntimeReadinessRegistry readinessRegistry;

    /**
     * 创建 Quarkus 就绪健康检查。
     *
     * @param readinessRegistry 运行时就绪注册表
     */
    @Inject
    public QuarkusReadinessHealthCheck(RuntimeReadinessRegistry readinessRegistry) {
        this.readinessRegistry = Objects.requireNonNull(readinessRegistry,
                "readinessRegistry must not be null");
    }

    /**
     * 将 DDD4J 就绪报告转换为 MicroProfile 健康检查结果。
     *
     * @return Quarkus 就绪端点返回的结果
     */
    @Override
    public HealthCheckResponse call() {
        ReadinessReport report = readinessRegistry.readiness();
        HealthCheckResponseBuilder response = HealthCheckResponse.named("ddd4j").withData("checks",
                report.results().size());
        return report.ready() ? response.up().build() : response.down().build();
    }
}
