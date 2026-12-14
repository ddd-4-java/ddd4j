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
package io.ddd4j.quarkus.config;

import org.eclipse.microprofile.config.Config;

/**
 * 投影的构建期选择和运行期装配共享配置键与默认值，不缓存配置源。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class QuarkusProjectionConfig {

    /**
     * 选择 Quarkus 投影运行模式的配置项。
     */
    public static final String MODE_KEY = "ddd4j.quarkus.cqrs.projection.mode";
    /**
     * 读取 Quarkus 投影调度 Cron 表达式的配置项。
     */
    public static final String CRON_KEY = "ddd4j.quarkus.cqrs.projection.cron";
    /**
     * 配置未给定时采用的默认投影 Cron 表达式。
     */
    public static final String DEFAULT_CRON = "*/30 * * * * ?";

    /**
     * 默认不注册投影任务。
     */
    public static final String OFF = "off";
    /**
     * 使用应用已有的投影拉取回调。
     */
    public static final String LEGACY = "legacy";
    /**
     * 启用持久投影的模式值。
     */
    public static final String DURABLE = "durable";

    /**
     * 配置投影初始调度表达式的属性名。
     */
    private static final String BOOTSTRAP_KEY = "ddd4j.quarkus.cqrs.projection.bootstrap-cron";
    /**
     * 原生调度声明与启动期校验共用同一个配置键，默认关闭。
     */
    public static final String BOOTSTRAP_CRON = "${" + BOOTSTRAP_KEY + ":off}";

    /**
     * 投影配置通过静态入口读取。
     */
    private QuarkusProjectionConfig() {
    }

    /**
     * 读取当前配置源的模式。合法性仍在视图启动阶段检查，避免改变仓储选择时序。
     *
     * @param config 当前配置源
     * @return 配置的模式，未设置时为 off
     */
    public static String mode(Config config) {
        return config.getOptionalValue(MODE_KEY, String.class).orElse(OFF);
    }

    /**
     * 按启动期约定检查保留的引导任务，禁止隐式创建定时任务。
     *
     * @param config 当前配置源
     */
    public static void validateBootstrap(Config config) {
        String bootstrap = config.getOptionalValue(BOOTSTRAP_KEY, String.class).orElse("off").replaceFirst("^\\p{javaWhitespace}+", "");
        if (!"off".equalsIgnoreCase(bootstrap) && !"disabled".equalsIgnoreCase(bootstrap)) {
            throw new IllegalStateException("projection.bootstrap-cron is reserved and must remain off or disabled");
        }
    }
}
