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
package io.ddd4j.micronaut.command;

import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.core.cqrs.command.CommandRegistry;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

/**
 * 按应用已有 Bean 分别补充命令注册表与总线。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Factory
public class MicronautCommandFactory {

    /**
     * 提供向 Micronaut 命令总线登记执行器的共享注册表。
     *
     * @return 新的命令执行器注册表
     */
    @Singleton
    @Requires(missingBeans = CommandRegistry.class)
    CommandRegistry commandRegistry() {
        return new CommandRegistry();
    }

    /**
     * 从 Micronaut 容器及显式注册项初始化应用命令总线。
     *
     * @param context  当前框架传入的执行或容器上下文
     * @param registry 接收命令执行器的共享注册表
     * @return 装配完毕的 Micronaut 命令总线
     */
    @Singleton
    @Requires(missingBeans = CommandBus.class)
    MicronautCommandBus commandBus(BeanContext context, CommandRegistry registry) {
        return new MicronautCommandBus(context, registry);
    }
}
