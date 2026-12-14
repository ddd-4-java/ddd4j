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

import io.ddd4j.core.api.R;
import io.ddd4j.core.cqrs.command.Command;
import io.ddd4j.core.cqrs.command.CommandExecutor;
import io.ddd4j.core.cqrs.command.CommandRegistry;
import io.micronaut.context.BeanContext;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * {@link MicronautCommandBus} 真实容器集成测试（Task 6.5）。
 *
 * <p>真实 Micronaut 容器（{@code @MicronautTest} 引导完整 {@code BeanContext}，
 * Bean 定义由 {@code micronaut-inject-java} 在编译期生成——见
 * {@code MicronautCommandBus} javadoc 的发现注记）＋真实 {@code @Singleton}
 * 执行器 Bean（零 mock）——完整验证「构造期 {@code BeanContext.getBeansOfType}
 * 收集 → CommandRegistry 整批注册 → DefaultCommandBus 快照组装」的装配链与
 * ddd4j-core 的分发契约。三用例与 SPI 侧 {@code CommandRegistryTest} 及
 * {@code SpringCommandBusIT}／{@code QuarkusCommandBusIT} 对齐：
 * <ol>
 *   <li>execute 返回 R.success（真实路由到业务 Handler）</li>
 *   <li>多类型执行器之一冲突 → 整批拒绝的 ISE 自构造器传播（同 4.4 注册语义）</li>
 *   <li>未注册命令走 ISE（与 ddd4j-core DefaultCommandBus 一致）</li>
 * </ol>
 *
 * <p>冲突轨说明：单个 {@code @MicronautTest} 只引导一个应用，若把冲突执行器注册
 * 为真实 Bean 会拖垮所有用例的总线装配，故以「预注册占位执行器的注册中心＋真实
 * 容器收集」承载冲突对——注册／快照语义走真实 {@code CommandRegistry}＋
 * {@code DefaultCommandBus} 构造链，容器轨仍为真实 {@code BeanContext} 收集。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DisplayName("MicronautCommandBus 真实容器 IT")
@MicronautTest
class MicronautCommandBusIT {

    /**
     * 保存 <code>bus</code> 对应的 <code>MicronautCommandBus</code> 数据。
     */
    @Inject
    MicronautCommandBus bus;

    /**
     * 保存 <code>context</code> 对应的 <code>BeanContext</code> 数据。
     */
    @Inject
    BeanContext context;

    /**
     * 验证<code>result.isOk()</code>为真，<code>result.getData()</code> 包含 <code>SampleCommandHandler.HANDLED</code>。
     */
    @Test
    void execute_已注册命令_应路由到真实Handler并返回成功() {
        R<String> result = bus.execute(new SampleCommand());

        assertThat(result.isOk()).isTrue();
        assertThat(result.getData()).isEqualTo(SampleCommandHandler.HANDLED);
    }

    /**
     * 验证<code>exception</code>非空，<code>exception.getMessage()</code> 包含 <code>SampleCommand.class.getName()</code>。
     */
    @Test
    void 装配期冲突_整批拒绝应自构造器传播() {
        // 预注册多类型占位执行器（SampleCommand + CompanionCommand），再以真实容器
        // 构造总线：collect 收集到容器中的 SampleCommandHandler 即与占位方在
        // SampleCommand 撞型 → CommandRegistry 整批拒绝的 ISE 自构造器直接传播
        // （装配期立即暴露，未拦截；不污染共享总线 Bean——本用例局部构造）。
        CommandRegistry registry = new CommandRegistry();
        registry.register(new OverlappingMultiTypeHandler());

        IllegalStateException exception = catchThrowableOfType(
                IllegalStateException.class, () -> new MicronautCommandBus(context, registry));

        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).contains(SampleCommand.class.getName());
    }

    /**
     * 验证<code>exception</code>非空，<code>exception.getMessage()</code> 包含 <code>UnknownCommand.class.getName()</code>。
     */
    @Test
    void execute_未注册命令_应抛ISE与ddd4j_core一致() {
        IllegalStateException exception = catchThrowableOfType(
                IllegalStateException.class, () -> bus.execute(new UnknownCommand()));

        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).contains(UnknownCommand.class.getName());
    }

    /**
     * 用于验证多类型处理器撞型拒绝的伴随命令。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class CompanionCommand implements Command {
    }

    /**
     * 用于验证未注册命令错误路径的测试命令。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class UnknownCommand implements Command {
    }

    /**
     * 多类型占位执行器（SampleCommand + CompanionCommand）：与容器中的
     * {@link SampleCommandHandler} 在 SampleCommand 撞型，验证后注册方被整批拒绝
     * （CompanionCommand 一并不落库）且 ISE 自构造器传播。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class OverlappingMultiTypeHandler implements CommandExecutor<Command> {

        /**
         * 执行 <code>supported Commands</code>，调用 <code>Collections.unmodifiableSet</code>、<code>Arrays.asList</code>。
         *
         * @return 当前操作得到的 <code>Set&lt;Class&lt;? extends Command&gt;&gt;</code> 结果
         */
        @Override
        public Set<Class<? extends Command>> supportedCommands() {
            return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(SampleCommand.class, CompanionCommand.class)));
        }

        /**
         * 执行占位命令。
         *
         * @param command 测试命令
         * @return 成功结果
         */
        @Override
        public R<?> execute(Command command) {
            return R.ok();
        }
    }
}
