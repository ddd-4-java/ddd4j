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
package io.ddd4j.helidon.extension;

import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.core.cqrs.command.DefaultCommandBus;
import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.core.health.RuntimeReadinessRegistry;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.helidon.Ddd4jHelidonConfig;
import io.ddd4j.helidon.Ddd4jHelidonRuntime;
import io.ddd4j.helidon.event.HelidonDomainEventPublisher;
import io.ddd4j.helidon.i18n.HelidonI18nProvider;
import io.ddd4j.helidon.projection.HelidonProjectionViewManager;
import io.ddd4j.helidon.scheduler.HelidonProjectionScheduler;
import io.ddd4j.helidon.subject.HelidonSubjectProvider;
import javax.enterprise.context.Dependent;
import javax.enterprise.context.RequestScoped;
import javax.enterprise.context.spi.CreationalContext;
import javax.enterprise.event.Observes;
import javax.enterprise.inject.spi.*;
import javax.enterprise.util.TypeLiteral;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Helidon MP 启动和关闭阶段的 ddd4j SPI CDI Extension。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public final class Ddd4jHelidonExtension implements Extension {

    /**
     * 汇总当前组件就绪状态的注册表。
     */
    private final RuntimeReadinessRegistry readinessRegistry = new RuntimeReadinessRegistry();
    /**
     * 本次部署的 CDI 解析器，统一跟踪扩展持有的引用。
     */
    private final HelidonBeanResolver resolver = new HelidonBeanResolver();
    /**
     * 当前容器装配并负责关闭的 DDD4J 运行时。
     */
    private Ddd4jHelidonRuntime runtime;
    /**
     * 负责在应用生命周期内管理投影任务的组件。
     */
    private HelidonProjectionViewManager projectionManager;
    /**
     * 当前运行实例拥有并负责关闭的调度器。
     */
    private HelidonProjectionScheduler ownedScheduler;

    /**
     * 执行清理动作并将后续失败合并至已有异常。
     *
     * @param firstFailure 已记录的原始清理异常
     * @param action       当前需要尝试执行的清理回调
     * @return 原异常或当前新出现的清理异常
     */
    private static Throwable cleanup(Throwable firstFailure, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | Error failure) {
            if (Objects.isNull(firstFailure)) {
                return failure;
            }
            if (firstFailure != failure) {
                firstFailure.addSuppressed(failure);
            }
        }
        return firstFailure;
    }

    /**
     * 根据配置为 CDI 容器登记 DDD4J 投影组件。
     *
     * @param event       当前框架生命周期或容器启动事件
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     */
    void registerProjection(@Observes AfterBeanDiscovery event, BeanManager beanManager) {
        if (new Ddd4jHelidonConfig().projectionEnabled()) {
            event.addBean().addType(ViewManager.class).addType(HelidonProjectionViewManager.class)
                    .scope(Singleton.class).createWith(context -> createProjection(beanManager));
        }
    }

    /**
     * 从 CDI 解析必要组件并装配 Helidon 视图管理器。
     *
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     * @return 用于运行显式投影配置的管理器
     */
    @SuppressWarnings({"unchecked"})
    private HelidonProjectionViewManager createProjection(BeanManager beanManager) {
        EventChunkReader<Object> reader = resolver.projectionBean(beanManager, new TypeLiteral<EventChunkReader<?>>() {
                }.getType(),
                EventChunkReader.class, NoopEventChunkReader.class);
        ProjectionPositionRepository positions = resolver.projectionBean(beanManager, ProjectionPositionRepository.class,
                ProjectionPositionRepository.class, InMemoryProjectionPositionRepository.class);
        if (Objects.isNull(reader) || Objects.isNull(positions)) {
            throw new IllegalStateException("Explicit Helidon projection requires EventChunkReader and ProjectionPositionRepository");
        }
        List<ProjectionView<?>> views = resolver.projectionViews(beanManager);
        ViewScheduler scheduler = resolver.bean(beanManager, ViewScheduler.class);
        if (Objects.isNull(scheduler)) {
            ownedScheduler = new HelidonProjectionScheduler();
            scheduler = ownedScheduler;
        }
        projectionManager = new HelidonProjectionViewManager(scheduler,
                new ProjectionRunner<>(new DefaultProjectionService(positions), reader), views);
        return projectionManager;
    }

    /**
     * 为 CDI 生命周期注册 DDD4J 就绪检查注册表。
     *
     * @param event 当前框架生命周期或容器启动事件
     */
    void registerReadinessRegistry(@Observes AfterBeanDiscovery event) {
        event.addBean()
                .addType(RuntimeReadinessRegistry.class)
                .scope(Singleton.class)
                .createWith(context -> readinessRegistry);
    }

    /**
     * Dependent 主体随当前 CDI 请求销毁。扩展只持有请求作用域代理。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface RequestSubject {
        /**
         * 在当前请求作用域内取得认证主体。
         *
         * @return 本次请求关联的主体
         */
        Subject get();
    }

    /**
     * 在 CDI 完成 Bean 发现后注册请求作用域的主体访问入口。
     *
     * @param event   用于添加请求作用域 Bean 的容器发现事件
     * @param manager 负责解析主体 Bean 的 CDI 管理器
     */
    void registerRequestSubject(@Observes AfterBeanDiscovery event, BeanManager manager) {
        event.addBean().beanClass(RequestSubject.class).addType(RequestSubject.class)
                .scope(RequestScoped.class)
                .createWith(context -> {
                    Bean<?> bean = manager.resolve(manager.getBeans(Subject.class));
                    Subject subject = (Subject) manager.getReference(bean, Subject.class, context);
                    return (RequestSubject) () -> subject;
                })
                .destroyWith((instance, context) -> context.release());
    }

    /**
     * 解析容器中的主体 Bean 并推迟到请求期间取值。
     *
     * @param manager 负责解析主体 Bean 的 CDI 管理器
     * @return 当前主体的读取函数，未装配主体时返回空值
     */
    private Supplier<Subject> subjectLookup(BeanManager manager) {
        Set<Bean<?>> beans = manager.getBeans(Subject.class);
        if (beans.isEmpty()) {
            return () -> null;
        }
        Bean<?> bean = manager.resolve(beans);
        if (Dependent.class.equals(bean.getScope())) {
            RequestSubject request = resolver.bean(manager, RequestSubject.class);
            return request::get;
        }
        // 正常作用域取得客户端代理，调用时由 CDI 选择当前请求或会话的主体。
        Subject subject = resolver.reference(manager, bean, Subject.class);
        return () -> subject;
    }

    /**
     * 在 CDI 部署完成后创建并启动 DDD4J 运行时。
     *
     * @param event       当前框架生命周期或容器启动事件
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     */
    void start(@Observes AfterDeploymentValidation event, BeanManager beanManager) {
        try {
            HelidonDomainEventPublisher publisher = new HelidonDomainEventPublisher(beanManager);
            SubjectProvider subjectProvider = resolver.bean(beanManager, SubjectProvider.class);
            if (Objects.isNull(subjectProvider)) {
                subjectProvider = new HelidonSubjectProvider(subjectLookup(beanManager), publisher);
            }
            I18nProvider i18nProvider = resolver.bean(beanManager, I18nProvider.class);
            if (Objects.isNull(i18nProvider)) {
                i18nProvider = new HelidonI18nProvider();
            }
            CommandBus commandBus = resolver.bean(beanManager, CommandBus.class);
            if (Objects.isNull(commandBus)) {
                commandBus = new DefaultCommandBus(resolver.commandExecutors(beanManager));
            }
            readinessRegistry.registerAll(resolver.readinessContributors(beanManager));
            runtime = new Ddd4jHelidonRuntime(publisher, subjectProvider, i18nProvider, commandBus,
                    readinessRegistry);
            runtime.start();
            if (new Ddd4jHelidonConfig().projectionEnabled()) {
                // CDI 解析歧义直接失败，禁止旧、新两套管理器同时启动。
                ViewManager manager = resolver.bean(beanManager, ViewManager.class);
                Objects.requireNonNull(manager, "explicit projection manager missing").start();
            }
            log.info("ddd4j Helidon runtime initialized");
        } catch (RuntimeException | Error failure) {
            try {
                stop(null);
            } catch (RuntimeException | Error closeFailure) {
                if (failure != closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            throw failure;
        }
    }

    /**
     * 在容器关闭前停止运行时、投影并清理已获取引用。
     *
     * @param event 当前框架生命周期或容器启动事件
     */
    void stop(@Observes BeforeShutdown event) {
        Throwable firstFailure = null;
        if (Objects.nonNull(projectionManager)) {
            firstFailure = cleanup(firstFailure, projectionManager::stop);
        }
        if (Objects.nonNull(ownedScheduler)) {
            firstFailure = cleanup(firstFailure, ownedScheduler::shutdown);
        }
        if (Objects.nonNull(runtime)) {
            firstFailure = cleanup(firstFailure, runtime::close);
        }
        for (CreationalContext<?> reference : resolver.drainReferences()) {
            firstFailure = cleanup(firstFailure, reference::release);
        }
        if (firstFailure instanceof RuntimeException) {
            throw (RuntimeException) firstFailure;
        }
        if (firstFailure instanceof Error) {
            throw (Error) firstFailure;
        }
    }
}
