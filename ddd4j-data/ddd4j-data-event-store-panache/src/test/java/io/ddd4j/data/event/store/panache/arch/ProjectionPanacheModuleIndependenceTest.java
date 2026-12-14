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
package io.ddd4j.data.event.store.panache.arch;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * ddd4j-data-event-store-panache 模块独立性自检：Quarkus Panache 实现的依赖面锁定。
 *
 * <p>本模块是 ProjectionPositionRepository SPI（core）在 Quarkus 运行时的落地，
 * 允许依赖 Quarkus／Panache 与当前线的 CDI／持久化／事务 API，但不得：
 * <ul>
 *   <li>引入 Spring（其装配归 ddd4j-runtime-spring——注意两边 {@code @Transactional}
 *       语义同名不同包，Quarkus 侧必须使用当前线的事务注解）</li>
 *   <li>引入 Vert.x（响应式存储归 R2DBC 模块）</li>
 * </ul>
 * 并以允许清单式规则 {@link #projection_panache_deps_allowlist} 锁定总依赖面，
 * 新增依赖必须显式加白并经 ADR 修订。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 1.0.x
 */
@AnalyzeClasses(packages = "io.ddd4j.data.event.store.panache", importOptions = {ImportOption.DoNotIncludeTests.class})
class ProjectionPanacheModuleIndependenceTest {

    /**
     * 检查整个事件存储模块的依赖。载荷编解码和初始化所需的依赖只供事件路径使用。
     */
    @ArchTest
    static final ArchRule projection_panache_deps_allowlist =
            classes().that().resideInAPackage("io.ddd4j.data.event.store.panache..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "io.ddd4j..",
                            "java..",
                            "jakarta..",
                            "io.quarkus..",
                            "org.hibernate..",
                            "com.fasterxml.jackson.databind..",
                            "org.slf4j",
                            "lombok.."
                    );

    /**
     * 检查点实体、仓储、位置 Mapper 和提交器继续执行迁包前的依赖限制。
     */
    @ArchTest
    static final ArchRule projection_does_not_use_event_dependencies =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.panache..")
                    .and().haveNameMatching(".*(Projection|PositionMapper).*")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.fasterxml.jackson.databind..",
                            "org.slf4j"
                    );

    /**
     * Panache 实现模块不得依赖 Spring（Spring 的投影装配归运行时模块；
     * Quarkus 模块严禁混入 Spring 刻板/事务注解）。
     */
    @ArchTest
    static final ArchRule no_spring_in_panache_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.panache..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework..");

    /**
     * Panache 实现模块不得依赖 Vert.x（响应式持久化实现归 -r2dbc 模块）。
     */
    @ArchTest
    static final ArchRule no_vertx_in_panache_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.panache..")
                    .should().dependOnClassesThat().resideInAPackage("io.vertx..");
}
