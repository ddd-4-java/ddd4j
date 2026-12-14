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
package io.ddd4j.spring.annotation;

import io.ddd4j.annotation.ddd.DDDAnnotation;
import org.springframework.core.annotation.AliasFor;
import org.springframework.stereotype.Component;

import java.lang.annotation.*;

/**
 * Spring 领域实体注解。
 * <p>
 * 标记一个类为 DDD 领域实体，自动融合 Spring {@link Component} 元注解，
 * 使被标注的类自动被 Spring 容器扫描并注册为 Component Bean。
 * 可通过 {@link #aggregateRoot()} 指定是否为聚合根。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DDDAnnotation
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Component
@Inherited
public @interface DomainEntity {

    /**
     * 判断当前实体是否声明为聚合根。
     *
     * @return 是否标记聚合根
     */
    boolean aggregateRoot() default false;

    /**
     * 获取 Spring 组件名称。
     *
     * @return Spring 组件名称；空字符串表示使用默认名称
     */
    @AliasFor(annotation = Component.class, attribute = "value")
    String value() default "";
}
