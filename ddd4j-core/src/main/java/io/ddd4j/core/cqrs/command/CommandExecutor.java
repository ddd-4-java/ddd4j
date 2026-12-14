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
package io.ddd4j.core.cqrs.command;

import io.ddd4j.core.api.R;

import java.util.Set;

/**
 * CQRS 命令执行器接口（写侧入口）。
 * <p>
 * 取代旧命令执行器实现，保持 ddd4j-core 的纯 Java 边界。
 *
 * <p><b>执行器契约</b></p>
 * <ul>
 *   <li><b>{@code supportedCommands}</b>：返回本执行器支持的命令类型集合，用于命令路由</li>
 *   <li><b>{@code execute}</b>：执行命令，返回 {@link R}</li>
 *   <li><b>线程模型</b>：执行器本身无状态，多实例可并行执行</li>
 * </ul>
 *
 * <p><b>注册与路由</b></p>
 * <p>
 * 业务方实现 {@code CommandExecutor}，由框架适配层扫描并注册到
 * {@code io.ddd4j.core.cqrs.command.CommandRegistry}：
 * </p>
 *
 * <pre>
 * // 业务侧实现
 * {@literal @}ApplicationService
 * public class CreateOrderCmdExe implements CommandExecutor&lt;CreateOrderCommand&gt; {
 *     {@literal @}Override
 *     public Set&lt;Class&lt;? extends Command&gt;&gt; supportedCommands() {
 *         return Set.of(CreateOrderCommand.class);
 *     }
 *
 *     {@literal @}Override
 *     public R&lt;?&gt; execute(CreateOrderCommand cmd) {
 *         Order order = new Order(cmd.getOrderId(), cmd.getTotal());
 *         orderRepository.save(order);
 *         return R.ok();
 *     }
 * }
 *
 * // 框架适配层（Spring/Quarkus/Guice）自动扫描 @ApplicationService
 * // 并注册到 CommandRegistry，按命令类型路由
 * </pre>
 *
 * @param <C> 命令类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
public interface CommandExecutor<C extends Command> {

    /**
     * 返回本执行器支持的命令类型集合。
     *
     * @return 支持的命令类型集合
     */
    Set<Class<? extends Command>> supportedCommands();

    /**
     * 执行命令。
     *
     * @param command 命令对象
     * @return 执行结果
     */
    R<?> execute(C command);
}
