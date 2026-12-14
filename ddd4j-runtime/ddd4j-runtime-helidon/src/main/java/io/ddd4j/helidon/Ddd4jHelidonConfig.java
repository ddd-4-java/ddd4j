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
package io.ddd4j.helidon;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;

import java.util.Objects;
import java.util.Optional;

/**
 * Helidon MP 配置访问边界，避免核心代码依赖 MicroProfile Config。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class Ddd4jHelidonConfig {

    /**
     * Helidon 容器提供的配置查询入口。
     */
    private final Config config;

    /**
     * 使用当前 MicroProfile 配置创建访问器。
     */
    public Ddd4jHelidonConfig() {
        this(ConfigProvider.getConfig());
    }

    /**
     * 使用指定配置源创建访问器。
     *
     * @param config MicroProfile 配置源
     */
    public Ddd4jHelidonConfig(Config config) {
        this.config = Objects.requireNonNull(config, "config must not be null");
    }

    /**
     * 读取可选配置值。
     *
     * @param <T>  配置值类型
     * @param name 配置名称
     * @param type 配置值类型
     * @return 可选配置值
     */
    public <T> Optional<T> value(String name, Class<T> type) {
        return config.getOptionalValue(name, type);
    }

    /**
     * 查看当前 Helidon 配置是否启用投影。
     *
     * @return 投影已配置开启时返回 true
     */
    public boolean projectionEnabled() {
        return value("ddd4j.cqrs.projection.enabled", Boolean.class).orElse(false);
    }
}
