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
package io.ddd4j.guice;

import com.google.common.eventbus.EventBus;
import com.google.inject.*;
import com.google.inject.name.Names;
import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.guice.projection.GuiceViewManager;
import io.ddd4j.guice.event.GuiceDomainEventPublisher;
import io.ddd4j.guice.i18n.GuiceI18nProvider;
import io.ddd4j.guice.subject.GuiceSubjectProvider;
import lombok.extern.slf4j.Slf4j;

import java.util.Objects;


/**
 * Ddd4j Google Guice 核心模块。
 * <p>
 * 注册核心 SPI 的 Guice 实现：
 * <ul>
 *   <li>{@link DomainEventPublisher} → {@link GuiceDomainEventPublisher}（基于 Guava EventBus）</li>
 *   <li>{@link SubjectProvider} → {@link GuiceSubjectProvider}（基于 Guice Injector）</li>
 *   <li>{@link I18nProvider} → {@link GuiceI18nProvider}（基于 ResourceBundle）</li>
 *   <li>{@link ProjectionPositionRepository} → 内存版（{@code InMemoryProjectionPositionRepository}，重启丢失）</li>
 * </ul>
 * <p>
 * 投影位置仓储默认使用内存实现。如需重启后保留投影进度，可使用 JDBC 持久化实现：
 * <pre>{@code
 * // 默认内存模式
 * Injector injector = Guice.createInjector(new Ddd4jGuiceModule());
 *
 * // JDBC 持久化模式（覆盖默认内存绑定）
 * Injector injector = Guice.createInjector(
 *     Modules.override(new Ddd4jGuiceModule())
 *            .with(new Ddd4jJdbcProjectionGuiceModule(dataSource))
 * );
 * }</pre>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @see Ddd4jJdbcProjectionGuiceModule
 * @since 2.0.x
 */
@Slf4j
public class Ddd4jGuiceModule extends AbstractModule {

    /**
     * 创建基础运行时；仅安装核心 SPI 和空闲命令总线，不安装投影、存储或 ORM。
     * 命令执行器仍通过现有 Ddd4jCommandGuiceModule 规则发现。
     *
     * @return 基础 Guice 模块
     */
    public static com.google.inject.Module basic() {
        return new AbstractModule() {
            @Override
            protected void configure() {
                bind(Ddd4jGuiceRuntime.class).asEagerSingleton();
                bind(DomainEventPublisher.class).to(GuiceDomainEventPublisher.class).in(Singleton.class);
                bind(SubjectProvider.class).to(GuiceSubjectProvider.class).in(Singleton.class);
                bind(I18nProvider.class).to(GuiceI18nProvider.class).in(Singleton.class);
                bind(EventBus.class).toInstance(new EventBus());
                install(new Ddd4jCommandGuiceModule());
            }
        };
    }

    /** \u628a DDD4J \u8fd0\u884c\u65f6\u4f7f\u7528\u7684\u57fa\u7840\u670d\u52a1\u6ce8\u518c\u5230 Guice\u3002 */
    @Override
    protected void configure() {
        // 启动期注册并托管全局 SPI；应用关闭时可从 Injector 获取后调用 close()。
        bind(Ddd4jGuiceRuntime.class).asEagerSingleton();
        // 注册 3 个核心 SPI
        bind(DomainEventPublisher.class).to(GuiceDomainEventPublisher.class).in(Singleton.class);
        bind(SubjectProvider.class).to(GuiceSubjectProvider.class).in(Singleton.class);
        bind(I18nProvider.class).to(GuiceI18nProvider.class).in(Singleton.class);
        bind(ProjectionPositionRepository.class).to(InMemoryProjectionPositionRepository.class).in(Singleton.class);
        // 默认线程池大小绑定（可通过 GuicePropertyLoader 覆盖）
        bindConstant().annotatedWith(Names.named(GuiceConstants.VIEW_MANAGER_THREAD_POOL_SIZE_KEY)).to(GuiceConstants.DEFAULT_THREAD_POOL_SIZE);
        bind(GuiceViewManager.class).in(Singleton.class);
        bind(ViewManager.class).to(GuiceViewManager.class);
        bind(ViewScheduler.class).to(GuiceViewManager.class);
        install(new Ddd4jCommandGuiceModule());
    }

    /**
     * 提供 Guava EventBus（单例）。
     *
     * @return Guava EventBus
     */
    @Provides
    @Singleton
    public EventBus eventBus() {
        EventBus bus = new EventBus();
        log.info("Guava EventBus created");
        return bus;
    }

    /**
     * 默认投影运行器。业务侧可在自己的模块中绑定更具体的事件读取器和运行器。
     *
     * @param projectionService 投影位置服务
     * @return 使用空事件读取器的投影运行器
     */
    public ProjectionRunner<Object> projectionRunner(ProjectionService projectionService) {
        return new ProjectionRunner<>(projectionService, new NoopEventChunkReader<>());
    }

    /**
     * 创建投影运行器，优先使用业务显式绑定的事件读取器。
     *
     * @param projectionService 投影位置服务
     * @param injector          当前 Guice 容器
     * @return 使用业务读取器或兼容空读取器的运行器
     */
    @Provides
    @Singleton
    public ProjectionRunner<Object> projectionRunner(ProjectionService projectionService,
                                                     Injector injector) {
        Binding<EventChunkReader<Object>> binding = injector.getExistingBinding(
                Key.get(new TypeLiteral<EventChunkReader<Object>>() {
                }));
        if (Objects.isNull(binding)) {
            return projectionRunner(projectionService);
        }
        return new ProjectionRunner<>(projectionService, binding.getProvider().get());
    }

    /**
     * 使用位置仓储提供投影服务。
     *
     * @param repository 投影位置仓储
     * @return 投影服务
     */
    @Provides
    @Singleton
    public ProjectionService projectionService(ProjectionPositionRepository repository) {
        return new DefaultProjectionService(repository);
    }

}
