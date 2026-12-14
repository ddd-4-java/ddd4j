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
package io.ddd4j.quarkus.command;

import io.ddd4j.core.api.R;
import io.ddd4j.core.cqrs.command.Command;
import io.ddd4j.core.cqrs.command.CommandExecutor;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.annotation.Annotation;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * {@link QuarkusCommandBus} 真实 ArC 容器集成测试（Task 6.4）。
 *
 * <p>真实 Quarkus 容器（{@code @QuarkusTest}，零配置引导——ArC 自带启动容器，
 * 不用 H2／数据源，无 tx 注解配置）＋真实 {@code @ApplicationScoped} 执行器 Bean
 * （零 mock）——完整验证「构造期 {@code Instance} 流式收集 → CommandRegistry
 * 整批注册 → DefaultCommandBus 快照组装」的装配链与 ddd4j-core 的分发契约。
 * 三用例与 SPI 侧 {@code CommandRegistryTest} 及 {@code SpringCommandBusIT}
 * （-spring 模块）对齐：
 * <ol>
 *   <li>execute 返回 R.success（真实路由到业务 Handler）</li>
 *   <li>多类型执行器之一冲突 → 整批拒绝以 Bean 创建失败传播（同 4.4 注册语义）</li>
 *   <li>未注册命令走 ISE（与 ddd4j-core DefaultCommandBus 一致）</li>
 * </ol>
 *
 * <p>冲突轨说明：单个 {@code @QuarkusTest} 只引导一个应用，若把冲突执行器注册
 * 为真实 Bean 会拖垮所有用例的总线装配，故以 {@link FixedInstance}（固定列表的
 * {@code Instance} 测试替身，仅替「发现」一环）承载冲突对——注册／快照语义
 * 走真实 {@code CommandRegistry}＋{@code DefaultCommandBus} 构造链。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DisplayName("QuarkusCommandBus 真实 ArC 容器 IT")
@QuarkusTest
class QuarkusCommandRegistrationIT {

    /**
     * 保存 <code>bus</code> 对应的 <code>QuarkusCommandBus</code> 数据。
     */
    @Inject
    QuarkusCommandBus bus;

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
     * 验证<code>exception</code>非空，<code>exception.getMessage()</code> 包含 <code>ConflictCommand.class.getName()</code>。
     */
    @Test
    void 装配期冲突_整批拒绝应传播为Bean创建失败() {
        Instance<CommandExecutor<?>> conflicting = new FixedInstance<>(List.of(
                new ExclusiveConflictHandler(), new OverlappingMultiTypeHandler()));

        IllegalStateException exception = catchThrowableOfType(
                IllegalStateException.class, () -> {
                    QuarkusCommandBus bus = new QuarkusCommandBus();
                    bus.executors = conflicting;
                    bus.onStart(null);
                });

        // CommandRegistry 整批拒绝的 ISE 自 QuarkusCommandBus 构造器直接传播
        // （Bean 创建失败——装配期立即暴露，未拦截）
        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).contains(ConflictCommand.class.getName());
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
     * 为测试场景提供 <code>Command</code> 的实现。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class ConflictCommand implements Command {
    }

    /**
     * 与被测主命令一同注册以触发装配冲突的测试命令。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class CompanionCommand implements Command {
    }

    /**
     * \u6ca1\u6709\u6ce8\u518c\u6267\u884c\u5668\u7684\u547d\u4ee4\u6837\u672c\uff0c\u7528\u6765\u9a8c\u8bc1\u547d\u4ee4\u5206\u53d1\u8fb9\u754c\u3002
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class UnknownCommand implements Command {
    }

    /**
     * 为测试场景提供 <code>CommandExecutor</code> 的实现。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class ExclusiveConflictHandler implements CommandExecutor<ConflictCommand> {

        /**
         * 执行 <code>supported Commands</code>，调用 <code>Set.of</code>。
         *
         * @return 返回表达式 <code>Set.of(ConflictCommand.class)</code>
         */
        @Override
        public Set<Class<? extends Command>> supportedCommands() {
            return Set.of(ConflictCommand.class);
        }

        /**
         * 执行 <code>execute</code>，调用 <code>R.ok</code>。
         *
         * @param command 传入此操作的 <code>ConflictCommand</code> 类型 <code>command</code>
         * @return 返回表达式 <code>R.ok()</code>
         */
        @Override
        public R<?> execute(ConflictCommand command) {
            return R.ok();
        }
    }

    /**
     * 多类型执行器（ConflictCommand + CompanionCommand）：与
     * {@link ExclusiveConflictHandler} 在 ConflictCommand 撞型，验证后注册方
     * 被整批拒绝（CompanionCommand 一并不落库）且 ISE 自构造器传播。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class OverlappingMultiTypeHandler implements CommandExecutor<Command> {

        /**
         * 执行 <code>supported Commands</code>，调用 <code>Set.of</code>。
         *
         * @return 返回表达式 <code>Set.of(ConflictCommand.class, CompanionCommand.class)</code>
         */
        @Override
        public Set<Class<? extends Command>> supportedCommands() {
            return Set.of(ConflictCommand.class, CompanionCommand.class);
        }

        /**
         * 执行 <code>execute</code>，调用 <code>R.ok</code>。
         *
         * @param command 传入此操作的 <code>Command</code> 类型 <code>command</code>
         * @return 返回表达式 <code>R.ok()</code>
         */
        @Override
        public R<?> execute(Command command) {
            return R.ok();
        }
    }

    /**
     * 固定列表的 {@link Instance} 测试替身（仅 {@code iterator()} 可用，
     * 其余容器查询操作不支持——本 IT 只经构造器的流式收集消费它）。
     *
     * @param <T> 枚举元素类型
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class FixedInstance<T> implements Instance<T> {

        /**
         * 保存 <code>elements</code> 对应的 <code>List&lt;T&gt;</code> 数据。
         */
        private final List<T> elements;

        /**
         * 初始化 <code>FixedInstance</code> 使用的 <code>elements</code>。
         *
         * @param elements 传入此操作的 <code>List&lt;T&gt;</code> 类型 <code>elements</code>
         */
        FixedInstance(List<T> elements) {
            this.elements = List.copyOf(elements);
        }

        /**
         * 执行 <code>iterator</code>，调用 <code>elements.iterator</code>。
         *
         * @return 返回表达式 <code>elements.iterator()</code>
         */
        @Override
        public Iterator<T> iterator() {
            return elements.iterator();
        }

        /**
         * 执行 <code>get</code> 对应的处理。
         *
         * @return 当前操作得到的 <code>T</code> 结果
         */
        @Override
        public T get() {
            throw new UnsupportedOperationException("fixed test instance");
        }

        /**
         * 执行 <code>select</code> 对应的处理。
         *
         * @param qualifiers 传入此操作的 <code>Annotation[]</code> 类型 <code>qualifiers</code>
         * @return 当前操作得到的 <code>Instance&lt;T&gt;</code> 结果
         */
        @Override
        public Instance<T> select(Annotation... qualifiers) {
            throw new UnsupportedOperationException("fixed test instance");
        }

        /**
         * 执行 <code>select</code> 对应的处理。
         *
         * @param <U>        当前操作使用的泛型类型
         * @param subtype    传入此操作的 <code>Class&lt;U&gt;</code> 类型 <code>subtype</code>
         * @param qualifiers 传入此操作的 <code>Annotation[]</code> 类型 <code>qualifiers</code>
         * @return 当前操作得到的 <code>Instance&lt;U&gt;</code> 结果
         */
        @Override
        public <U extends T> Instance<U> select(Class<U> subtype, Annotation... qualifiers) {
            throw new UnsupportedOperationException("fixed test instance");
        }

        /**
         * 执行 <code>select</code> 对应的处理。
         *
         * @param <U>        当前操作使用的泛型类型
         * @param subtype    传入此操作的 <code>jakarta.enterprise.util.TypeLiteral&lt;U&gt;</code> 类型 <code>subtype</code>
         * @param qualifiers 传入此操作的 <code>Annotation[]</code> 类型 <code>qualifiers</code>
         * @return 当前操作得到的 <code>Instance&lt;U&gt;</code> 结果
         */
        @Override
        public <U extends T> Instance<U> select(jakarta.enterprise.util.TypeLiteral<U> subtype,
                                                Annotation... qualifiers) {
            throw new UnsupportedOperationException("fixed test instance");
        }

        /**
         * 读取<code>false</code> 的当前值。
         *
         * @return 返回表达式 <code>false</code>
         */
        @Override
        public boolean isUnsatisfied() {
            return false;
        }

        /**
         * 读取<code>false</code> 的当前值。
         *
         * @return 返回表达式 <code>false</code>
         */
        @Override
        public boolean isAmbiguous() {
            return false;
        }

        /**
         * 执行 <code>destroy</code> 对应的处理。
         *
         * @param instance 传入此操作的 <code>T</code> 类型 <code>instance</code>
         */
        @Override
        public void destroy(T instance) {
            throw new UnsupportedOperationException("fixed test instance");
        }

        /**
         * 执行 <code>get Handle</code> 对应的处理。
         *
         * @return 当前操作得到的 <code>Handle&lt;T&gt;</code> 结果
         */
        @Override
        public Handle<T> getHandle() {
            throw new UnsupportedOperationException("fixed test instance");
        }

        /**
         * 执行 <code>handles</code> 对应的处理。
         *
         * @return 当前操作得到的 <code>Iterable&lt;? extends Handle&lt;T&gt;&gt;</code> 结果
         */
        @Override
        public Iterable<? extends Handle<T>> handles() {
            throw new UnsupportedOperationException("fixed test instance");
        }
    }
}
