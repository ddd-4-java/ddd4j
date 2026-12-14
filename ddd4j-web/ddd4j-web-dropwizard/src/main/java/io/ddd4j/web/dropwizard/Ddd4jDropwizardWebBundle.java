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
package io.ddd4j.web.dropwizard;

import io.ddd4j.dropwizard.Ddd4jLogbackAccessRequestLogFactory;
import io.dropwizard.core.Configuration;
import io.dropwizard.core.ConfiguredBundle;
import io.dropwizard.core.setup.Bootstrap;
import io.dropwizard.core.setup.Environment;

import java.util.Objects;
import java.util.function.Function;

/**
 * 注册 ddd4j Jersey 过滤器与异常映射器的 Dropwizard Bundle。
 *
 * @param <C> 宿主提供的 Dropwizard 配置类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class Ddd4jDropwizardWebBundle<C extends Configuration> implements ConfiguredBundle<C> {

    /**
     * 从 Dropwizard 应用配置取得 DDD4J Web 配置的函数。
     */
    private final Function<C, Ddd4jDropwizardWebConfiguration> configurationResolver;

    /**
     * 使用默认 Web 配置解析器创建 Bundle。
     */
    public Ddd4jDropwizardWebBundle() {
        this(configuration -> new Ddd4jDropwizardWebConfiguration());
    }

    /**
     * 使用指定 Web 配置解析器创建 Bundle。
     *
     * @param configurationResolver 从应用配置获取 Web 配置的函数
     */
    public Ddd4jDropwizardWebBundle(Function<C, Ddd4jDropwizardWebConfiguration> configurationResolver) {
        this.configurationResolver = Objects.requireNonNull(configurationResolver,
                "configurationResolver must not be null");
    }

    /**
     * 提供 Web Bundle 的框架引导初始化入口。
     *
     * @param bootstrap Dropwizard 启动引导对象
     */
    @Override
    public void initialize(Bootstrap<?> bootstrap) {
        // Dropwizard Web 接线只依赖 run 阶段已经构造完成的 Jersey Environment。
    }

    /**
     * 在已启动的 Dropwizard 应用中装配请求和响应处理组件。
     *
     * @param configuration 当前应用的配置对象
     * @param environment   当前 Dropwizard 应用环境
     */
    @Override
    public void run(C configuration, Environment environment) {
        Ddd4jDropwizardWebConfiguration webConfiguration = Objects.requireNonNull(
                configurationResolver.apply(configuration), "web configuration must not be null");
        if (Objects.nonNull(configuration)) {
            Ddd4jLogbackAccessRequestLogFactory.configure(configuration);
        }
        environment.jersey().register(new Ddd4jDropwizardRequestFilter(webConfiguration));
        environment.jersey().register(new Ddd4jDropwizardResponseFilter());
        Ddd4jDropwizardExceptionMapper exceptionMapper = new Ddd4jDropwizardExceptionMapper();
        environment.jersey().register(exceptionMapper);
        environment.jersey().register(new Ddd4jDropwizardIllegalStateExceptionMapper(exceptionMapper));
    }
}
