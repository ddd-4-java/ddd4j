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
package io.ddd4j.data.projection.mybatis.arch;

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
 *   <li>不得引入 Spring（其实现归 ddd4j-data-event-store-jpa）</li>
 *   <li>不得引入 Quarkus（其实现归 ddd4j-data-event-store-panache）</li>
 * </ul>
 * 并以允许清单式规则 {@link #mybatis_impl_deps_allowlist} 锁定总依赖面，
 * 新增依赖必须显式加白并经 ADR 修订。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@AnalyzeClasses(packages = "io.ddd4j.data.projection.mybatis", importOptions = {ImportOption.DoNotIncludeTests.class})
class ProjectionMybatisModuleIndependenceTest {

    /**
     * MyBatis 实现模块依赖允许清单：仅 JDK（java..）、io.ddd4j 家族模块、MyBatis 全家桶
     * （MyBatis.. 在 org.apache.ibatis.. 下）与 Lombok 编译期标记（jakarta.. 预留：主代码
     * 当前未用，若引入 Jakarta API 无需改规则）。
     */
    @ArchTest
    static final ArchRule mybatis_impl_deps_allowlist =
            classes().that().resideInAPackage("io.ddd4j.data.projection.mybatis..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "io.ddd4j..",
                            "java..",
                            "jakarta..",
                            "org.apache.ibatis..",
                            "lombok.."
                    );

    /**
     * MyBatis 实现模块不得依赖 Spring（Spring 系运行时实现归 -jpa 模块；
     * Javalin/Vert.x 栈严禁混入 Spring 刻板/事务设施）。
     */
    @ArchTest
    static final ArchRule no_spring_in_mybatis_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.projection.mybatis..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework..");

    /**
     * MyBatis 实现模块不得依赖 Quarkus（Quarkus 运行时实现归 -panache 模块；
     * 本模块零容器，防误引任何 CDI/Quarkus 设施）。
     */
    @ArchTest
    static final ArchRule no_quarkus_in_mybatis_module =
            noClasses().that().resideInAPackage("io.ddd4j.data.projection.mybatis..")
                    .should().dependOnClassesThat().resideInAPackage("io.quarkus..");
}
