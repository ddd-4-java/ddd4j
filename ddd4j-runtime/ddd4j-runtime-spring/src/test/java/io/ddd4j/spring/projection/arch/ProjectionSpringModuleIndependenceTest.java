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
package io.ddd4j.spring.projection.arch;

import com.tngtech.archunit.core.domain.JavaClass.Predicates;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.EntityManagerFactory;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * ddd4j-data-projection-spring 模块独立性自检：Spring 投影调度适配器的依赖面锁定。
 *
 * <p>本模块是 ViewScheduler / ViewManager SPI 在 Spring 系运行时
 * （WebMVC/WebFlux/Helidon-Spring）的装配适配器，允许依赖 Spring Framework
 * （spring-context/spring-scheduling/spring-tx），但不得：
 * <ul>
 *   <li>引入 Quarkus（Quarkus 运行时适配归 ddd4j-data-projection-quarkus）</li>
 *   <li>引入 Micronaut（Micronaut 运行时适配归后续模块）</li>
 *   <li>引入 JPA 持久化实现。Spring 条件提交适配器只持有 JPA 工厂，持久化逻辑由数据模块实现。</li>
 * </ul>
 * 并以允许清单式规则 {@link #projection_spring_deps_allowlist} 锁定总依赖面，
 * 新增依赖必须显式加白并经 ADR 修订。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@AnalyzeClasses(packages = {"io.ddd4j.spring.projection", "io.ddd4j.spring.scheduler", "io.ddd4j.spring.repository.jpa"}, importOptions = {ImportOption.DoNotIncludeTests.class})
class ProjectionSpringModuleIndependenceTest {

    /**
     * Spring 投影调度适配器依赖允许清单：仅 JDK（java..）、io.ddd4j 家族模块
     * （投影契约来自 ddd4j-core/ddd4j-data-projection）与 Spring Framework
     * （spring-context/spring-tx/spring-scheduling 刻板与调度）。
     */
    @ArchTest
    static final ArchRule projection_spring_deps_allowlist =
            classes().that().resideInAnyPackage("io.ddd4j.spring.projection..", "io.ddd4j.spring.scheduler..", "io.ddd4j.spring.repository.jpa..")
                    .and().doNotHaveFullyQualifiedName("io.ddd4j.spring.projection.MicrometerProjectionMetrics")
                    .and().doNotHaveFullyQualifiedName("io.ddd4j.spring.projection.SpringJpaViewManager")
                    .and().doNotHaveFullyQualifiedName("io.ddd4j.spring.scheduler.SpringViewScheduler")
                    .and().doNotHaveFullyQualifiedName("io.ddd4j.spring.projection.SpringProjectionCommitter")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "io.ddd4j..",
                            "java..",
                            "org.springframework..",
                            "lombok.."
                    );

    /**
     * 条件提交适配器需要 JPA 工厂以取得与当前 Spring 事务绑定的实体管理器。
     */
    @ArchTest
    static final ArchRule projection_committer_dependencies = classes().that()
            .haveFullyQualifiedName("io.ddd4j.spring.projection.SpringProjectionCommitter")
            .should().onlyDependOnClassesThat(Predicates.resideInAnyPackage(
                            "io.ddd4j..", "java..", "org.springframework..", "lombok..")
                    .or(Predicates.equivalentTo(EntityManagerFactory.class)));

    /**
     * 指标适配器可以访问 Micrometer 的仪表 API。
     */
    @ArchTest
    static final ArchRule metrics_dependencies = classes().that()
            .haveFullyQualifiedName("io.ddd4j.spring.projection.MicrometerProjectionMetrics")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    "io.ddd4j..", "java..", "org.springframework..", "lombok..", "io.micrometer.core.instrument..");

    /**
     * 旧版视图管理器和调度器通过 SLF4J 记录生命周期。
     */
    @ArchTest
    static final ArchRule legacy_view_dependencies = classes().that()
            .haveFullyQualifiedName("io.ddd4j.spring.projection.SpringJpaViewManager").or()
            .haveFullyQualifiedName("io.ddd4j.spring.scheduler.SpringViewScheduler")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    "io.ddd4j..", "java..", "org.springframework..", "lombok..", "org.slf4j");

    /**
     * Spring 适配器不得依赖 Quarkus（Quarkus 运行时适配归 -quarkus 模块；
     * Spring 模块严禁混入 Quarkus/CDI 刻板）。
     */
    @ArchTest
    static final ArchRule no_quarkus_in_projection_spring =
            noClasses().that().resideInAnyPackage("io.ddd4j.spring.projection..", "io.ddd4j.spring.scheduler..", "io.ddd4j.spring.repository.jpa..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "io.quarkus..",
                            "jakarta.enterprise..",
                            "jakarta.inject.."
                    );

    /**
     * Spring 适配器不得依赖 Micronaut（Micronaut 运行时适配归后续模块）。
     */
    @ArchTest
    static final ArchRule no_micronaut_in_projection_spring =
            noClasses().that().resideInAnyPackage("io.ddd4j.spring.projection..", "io.ddd4j.spring.scheduler..", "io.ddd4j.spring.repository.jpa..")
                    .should().dependOnClassesThat().resideInAPackage("io.micronaut..");
}
