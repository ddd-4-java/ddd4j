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
package io.ddd4j.guice.command.javalin;

import java.util.Objects;
import java.util.Collections;
import com.google.inject.Guice;
import io.ddd4j.core.api.R;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.guice.module.GuiceCommandModule;
import io.ddd4j.core.cqrs.command.Command;
import io.ddd4j.core.cqrs.command.CommandExecutor;
import io.javalin.Javalin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * {@link JavalinCommandBus} 真实 Javalin 启动 + ServiceLoader 发现集成测试
 * （Task 6.7）。
 *
 * <p>真实发现链（test classpath 的
 * {@code META-INF/services/io.ddd4j.core.cqrs.command.CommandExecutor} 注册样例执行器，
 * JDK {@link ServiceLoader} 迭代成集合供入 {@code create} 工厂）＋真实执行器服务
 * （零 mock）——完整验证「真实 Javalin 应用启动（{@code start(0)} 随机端口）→
 * ServiceLoader 迭代收集 → CommandRegistry 整批注册 → DefaultCommandBus 快照组装」
 * 的装配链与 ddd4j-core 的分发契约。三用例与 SPI 侧 {@code CommandRegistryTest} 及
 * {@code SpringCommandBusIT}／{@code HelidonCommandBusIT} 对齐：
 * <ol>
 *   <li>execute 返回 R.success（真实路由到业务 Handler）</li>
 *   <li>多类型执行器之一冲突 → 整批拒绝的 ISE 自工厂传播（同 4.4 注册语义）</li>
 *   <li>未注册命令走 ISE（与 ddd4j-core DefaultCommandBus 一致）</li>
 * </ol>
 *
 * <p>发现轨说明：Javalin 无容器——候选由 JDK SPI 枚举（集成方供入 {@code create}
 * 的 {@code Collection} 即本测试的 ServiceLoader 迭代产物，与生产接法一致）；
 * 总线 {@code execute} 为同步调用，不依赖 Javalin 的 HTTP 回路（IT 不挂任何
 * handler，验证分发与 Web 层解耦）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DisplayName("JavalinCommandBus 真实 Javalin 启动 + ServiceLoader 发现 IT")
class JavalinCommandBusIT {

    /**
     * 真实 Javalin 应用实例（随机端口启动，IT 全程生命周期自管）。
     */
    private Javalin app;

    /** \u6d4b\u8bd5\u6267\u884c\u524d\u6267\u884c <code>Javalin.create()</code> \u5b8c\u6210\u8d44\u6e90\u51c6\u5907\u3002 */
    @BeforeEach
    void startJavalin() {
        app = Javalin.create(cfg -> {
        }).start(0);
    }

    /** \u6d4b\u8bd5\u7ed3\u675f\u540e\u6267\u884c <code>app.stop()</code> \u5b8c\u6210\u8d44\u6e90\u56de\u6536\u6216\u72b6\u6001\u6062\u590d\u3002 */
    @AfterEach
    void stopJavalin() {
        if (Objects.nonNull(app)) {
            app.stop();
        }
    }

    /** 同一业务执行器可由 Javalin 配置期工厂或 Guice Injector 路由。 */
    @Test
    void factoryAndInjectorRouteTheSameExecutor() {
        SampleCommandHandler handler = new SampleCommandHandler();
        CommandBus injected = Guice.createInjector(new GuiceCommandModule(),
                binder -> binder.bind(SampleCommandHandler.class).toInstance(handler)).getInstance(CommandBus.class);
        for (CommandBus bus : Arrays.asList(JavalinCommandBus.create(Collections.singletonList(handler)), injected)) {
            R<String> result = bus.execute(new SampleCommand());
            assertThat(result.getData()).isEqualTo(SampleCommandHandler.HANDLED);
        }
    }

    /**
     * 每用例独立装配总线（构造即快照、无共享可变状态），保持用例间隔离。
     * 发现轨为真实 JDK {@link ServiceLoader}（{@link #discover}）。
     *
     * @return 经真实 ServiceLoader 发现装配的总线
     */
    private JavalinCommandBus assemble() {
        return JavalinCommandBus.create(app, discover());
    }

    /**
     * 真实发现轨：迭代 test classpath 的
     * {@code META-INF/services/io.ddd4j.core.cqrs.command.CommandExecutor} 声明成
     * 候选集合（本方法即 raw 泛型收口点，集成方同款接法见
     * {@code JavalinCommandBus} javadoc）。
     *
     * @return ServiceLoader 发现的执行器候选集合
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<CommandExecutor<?>> discover() {
        List<CommandExecutor<?>> executors = new ArrayList<>();
        for (CommandExecutor executor : ServiceLoader.load(CommandExecutor.class)) {
            executors.add(executor);
        }
        return executors;
    }

    /** \u9a8c\u8bc1<code>result.isOk()</code>\u4e3a\u771f\uff0c<code>result.getData()</code> \u5305\u542b <code>SampleCommandHandler.HANDLED</code>\u3002 */
    @Test
    void execute_已注册命令_应路由到真实Handler并返回成功() {
        JavalinCommandBus bus = assemble();

        R<String> result = bus.execute(new SampleCommand());

        assertThat(result.isOk()).isTrue();
        assertThat(result.getData()).isEqualTo(SampleCommandHandler.HANDLED);
    }

    /** \u9a8c\u8bc1<code>exception</code>\u975e\u7a7a\uff0c<code>exception.getMessage()</code> \u5305\u542b <code>SampleCommand.class.getName()</code>\u3002 */
    @Test
    void 装配期冲突_整批拒绝应自工厂传播() {
        // 供入「多类型占位执行器（SampleCommand + CompanionCommand）+ 真实
        // ServiceLoader 发现的候选集合」：占位方与 services 文件中的
        // SampleCommandHandler 在 SampleCommand 撞型 → CommandRegistry 整批拒绝的
        // ISE 自 create 工厂直接传播（装配期立即暴露，未拦截）。
        List<CommandExecutor<?>> executors = new ArrayList<>();
        executors.add(new OverlappingMultiTypeHandler());
        executors.addAll(discover());

        IllegalStateException exception = catchThrowableOfType(
                IllegalStateException.class, () -> JavalinCommandBus.create(app, executors));

        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).contains(SampleCommand.class.getName());
    }

    /** \u9a8c\u8bc1<code>exception</code>\u975e\u7a7a\uff0c<code>exception.getMessage()</code> \u5305\u542b <code>UnknownCommand.class.getName()</code>\u3002 */
    @Test
    void execute_未注册命令_应抛ISE与ddd4j_core一致() {
        JavalinCommandBus bus = assemble();

        IllegalStateException exception = catchThrowableOfType(
                IllegalStateException.class, () -> bus.execute(new UnknownCommand()));

        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).contains(UnknownCommand.class.getName());
    }

    /** \u4e0e\u4e3b\u8981\u6d4b\u8bd5\u547d\u4ee4\u5e76\u884c\u6ce8\u518c\u7684\u7b2c\u4e8c\u79cd\u547d\u4ee4\u6837\u672c\u3002 */
    static class CompanionCommand implements Command {
    }

    /** \u6ca1\u6709\u6ce8\u518c\u6267\u884c\u5668\u7684\u547d\u4ee4\u6837\u672c\uff0c\u7528\u6765\u9a8c\u8bc1\u547d\u4ee4\u5206\u53d1\u8fb9\u754c\u3002 */
    static class UnknownCommand implements Command {
    }

    /**
     * 多类型占位执行器（SampleCommand + CompanionCommand）：与 services 文件中的
     * {@link SampleCommandHandler} 在 SampleCommand 撞型，验证后供入方被整批拒绝
     * （CompanionCommand 一并不落库）且 ISE 自工厂传播。刻意不注册进
     * services 文件（占位方经 {@code create} 的 Collection 直入，撞型由发现轨触发）。
     */
    static class OverlappingMultiTypeHandler implements CommandExecutor<Command> {

        /**
         * 声明当前处理器可以接收的命令类型。
         *
         * <p>测试夹具会调用 <code>Arrays.asList(SampleCommand.class, CompanionCommand.class)</code>。</p>
         *
         * @return 支持的命令类型集合
         */
        @Override
        public Set<Class<? extends Command>> supportedCommands() {
            return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(SampleCommand.class, CompanionCommand.class)));
        }

        /**
         * 用当前处理器执行传入命令或操作。
         *
         * <p>测试夹具会调用 <code>R.ok()</code>。</p>
         *
         * @param command 命令对象
         * @return 实际返回<code>R.ok()</code>
         */
        @Override
        public R<?> execute(Command command) {
            return R.ok();
        }
    }
}
