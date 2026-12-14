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
package io.ddd4j.data.event.store.mybatis.arch;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * ddd4j-data-event-store-mybatis 模块独立性自检：MyBatis 实现的依赖面锁定（ADR-0005）。
 *
 * <p>本模块是 core {@code ProjectionPositionRepository} SPI 在 Javalin／Vert.x 等
 * 轻量运行时的 SQL-first 落地，允许依赖 MyBatis，但不得引入<b>任何</b>运行时框架
 * ——本模块刻意保持零容器（Javalin／Vert.x 本体也不依赖，集成方自行装配）：
 * <ul>
 *   <li>不得引入 Spring（其装配归 ddd4j-runtime-spring）</li>
 *   <li>不得引入 Quarkus（其实现归 ddd4j-data-event-store-panache）</li>
 * </ul>
 * 并以允许清单式规则 {@link #mybatis_impl_deps_allowlist} 锁定总依赖面，
 * 新增依赖必须显式加白并经 ADR 修订。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@AnalyzeClasses(packages = "io.ddd4j.data.event.store.mybatis", importOptions = {ImportOption.DoNotIncludeTests.class})
class ProjectionMybatisModuleIndependenceTest {

    /**
     * 检查整个事件存储模块的依赖。载荷编解码和初始化所需的依赖只供事件路径使用。
     */
    @ArchTest
    static final ArchRule mybatis_impl_deps_allowlist =
            classes().that().resideInAPackage("io.ddd4j.data.event.store.mybatis..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "io.ddd4j..",
                            "java..",
                            "jakarta..",
                            "org.apache.ibatis..",
                            "com.fasterxml.jackson.databind..",
                            "com.fasterxml.jackson.annotation",
                            "cn.hutool.core.io.resource",
                            "org.slf4j",
                            "lombok.."
                    );

    /**
     * 检查点实体、仓储、位置 Mapper 和提交器继续执行迁包前的依赖限制。
     */
    @ArchTest
    static final ArchRule projection_does_not_use_event_dependencies =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.mybatis..")
                    .and().haveNameMatching(".*(Projection|PositionMapper).*")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.fasterxml.jackson.databind..",
                            "com.fasterxml.jackson.annotation",
                            "cn.hutool.core.io.resource",
                            "org.slf4j"
                    );

    /**
     * MyBatis 实现模块不得依赖 Spring（Spring 的投影装配归运行时模块；
     * Javalin/Vert.x 栈严禁混入 Spring 刻板/事务设施）。
     */
    @ArchTest
    static final ArchRule no_spring_in_mybatis_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.mybatis..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework..");

    /**
     * MyBatis 实现模块不得依赖 Quarkus（Quarkus 运行时实现归 -panache 模块；
     * 本模块零容器，防误引任何 CDI/Quarkus 设施）。
     */
    @ArchTest
    static final ArchRule no_quarkus_in_mybatis_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.event.store.mybatis..")
                    .should().dependOnClassesThat().resideInAPackage("io.quarkus..");
}
