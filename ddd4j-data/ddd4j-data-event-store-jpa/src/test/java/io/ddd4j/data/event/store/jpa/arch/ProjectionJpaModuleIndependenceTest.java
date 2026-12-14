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
package io.ddd4j.data.event.store.jpa.arch;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import io.ddd4j.data.event.store.jpa.JpaEventStore;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 约束 JPA 事件存储与投影检查点的依赖方向，容器装配由 runtime 负责。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@AnalyzeClasses(packages = "io.ddd4j.data.event.store.jpa", importOptions = {ImportOption.DoNotIncludeTests.class})
class ProjectionJpaModuleIndependenceTest {

    /**
     * 投影仓储和提交器均不得直接依赖具体运行时或 JPA 供应商。
     */
    @ArchTest
    static final ArchRule neutral_jpa_has_no_platform_dependency =
            noClasses().that().haveSimpleName("EntityManagerProjectionPositionRepository")
                    .or().haveSimpleName("JpaProjectionCommitter")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework..", "io.quarkus..", "org.hibernate..", "io.ddd4j.spring..",
                            "io.ddd4j.quarkus..");

    /**
     * 检查整个 JPA 事件存储包。事件序列化使用的 Jackson 依赖另按入口限定。
     */
    @ArchTest
    static final ArchRule jpa_impl_deps_allowlist =
            classes().that().resideInAPackage("io.ddd4j.data.event.store.jpa..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "io.ddd4j..",
                            "java..",
                            "jakarta..",
                            "javax..",
                            "org.springframework..",
                            "org.hibernate..",
                            "lombok..",
                            "com.fasterxml.jackson.databind.."
                    );

    /**
     * 只有事件入口需要创建默认序列化器，检查点、实体和仓储均不得直接依赖 Jackson。
     */
    @ArchTest
    static final ArchRule only_event_store_configures_jackson =
            noClasses().that().doNotHaveFullyQualifiedName(JpaEventStore.class.getName())
                    .should().dependOnClassesThat().resideInAnyPackage("com.fasterxml.jackson..", "tools.jackson..");

    /**
     * JPA 实现模块不得依赖 Quarkus。
     */
    @ArchTest
    static final ArchRule no_quarkus_in_jpa_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.jpa..")
                    .should().dependOnClassesThat().resideInAPackage("io.quarkus..");

    /**
     * JPA 实现模块不得依赖 Micronaut（防误引其它运行时依赖）。
     */
    @ArchTest
    static final ArchRule no_micronaut_in_jpa_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.jpa..")
                    .should().dependOnClassesThat().resideInAPackage("io.micronaut..");

    /**
     * JPA 实现模块不得依赖 Vert.x（防误引响应式运行时依赖）。
     */
    @ArchTest
    static final ArchRule no_vertx_in_jpa_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.jpa..")
                    .should().dependOnClassesThat().resideInAPackage("io.vertx..");

    /**
     * JPA 实现模块不得依赖 Dropwizard（防误引其它运行时依赖）。
     */
    @ArchTest
    static final ArchRule no_dropwizard_in_jpa_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.jpa..")
                    .should().dependOnClassesThat().resideInAPackage("io.dropwizard..");
}
