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
package io.ddd4j.extension.pf4j.annotation;

import java.lang.annotation.*;

/**
 * 扩展点注解：用于标注某个功能扩展点的信息
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Documented
@Inherited
public @interface ExtensionMapping {

    /**
     * 获取扩展点标识。
     *
     * @return 扩展点标识
     */
    public String id() default "";

    /**
     * 获取扩展点标题。
     *
     * @return 扩展点标题
     */
    public String title() default "";

    /**
     * 获取扩展点版本。
     *
     * @return 扩展点版本
     */
    public String ver() default "1.0.0";

    /**
     * 获取扩展点描述。
     *
     * @return 扩展点描述
     */
    public String desc() default "";

}
