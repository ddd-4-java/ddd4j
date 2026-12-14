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
package io.ddd4j.dropwizard.projection;

import io.ddd4j.core.cqrs.readmodel.DefaultProjectionService;
import io.ddd4j.core.cqrs.readmodel.EventChunkReader;
import io.ddd4j.core.cqrs.readmodel.InMemoryProjectionPositionRepository;
import io.ddd4j.core.cqrs.readmodel.NoopEventChunkReader;
import io.ddd4j.core.cqrs.readmodel.ProjectionPositionRepository;
import io.ddd4j.core.cqrs.readmodel.ProjectionRunner;
import io.ddd4j.core.cqrs.readmodel.ProjectionView;
import io.ddd4j.core.cqrs.readmodel.ViewScheduler;
import io.dropwizard.setup.Environment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 在 Bundle 配置期校验持久投影并冻结视图集合，延迟到取得 Environment 后再创建运行器。
 *
 * @param <E> 事件类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class DropwizardProjectionFactory<E> {
    /**
     * 保存投影消费位置的仓储。
     */
    private final ProjectionPositionRepository repository;
    /**
     * 从检查点开始读取事件批次的组件。
     */
    private final EventChunkReader<E> reader;
    /**
     * 接收投影事件的视图集合。
     */
    private final List<ProjectionView<?>> views;
    /**
     * 触发投影任务的调度器。
     */
    private final ViewScheduler scheduler;

    /**
     * 保存当前应用的投影装配参数，此时不创建线程或注册全局服务。
     *
     * @param repository 持久位置仓储
     * @param reader     真实事件来源
     * @param views      应用视图
     * @param scheduler  应用借出的调度器，缺省时由管理器创建并负责关闭
     */
    public DropwizardProjectionFactory(ProjectionPositionRepository repository, EventChunkReader<E> reader,
                                       Collection<? extends ProjectionView<E>> views, ViewScheduler scheduler) {
        this.repository = Objects.requireNonNull(repository, "Explicit projection requires a position repository");
        this.reader = Objects.requireNonNull(reader, "Explicit projection requires an event reader");
        if (repository instanceof InMemoryProjectionPositionRepository || reader instanceof NoopEventChunkReader<?>) {
            throw new IllegalArgumentException("Explicit durable projection requires a real reader and persistent repository");
        }
        List<ProjectionView<?>> snapshot = new ArrayList<>(views);
        snapshot.forEach(view -> Objects.requireNonNull(view, "view must not be null"));
        this.views = Collections.unmodifiableList(snapshot);
        this.scheduler = scheduler;
    }

    /**
     * 为本次应用启动创建独立的运行器及视图管理器。
     *
     * @param environment 当前应用环境
     * @return 尚未启动的视图管理器
     */
    public DropwizardProjectionViewManager create(Environment environment) {
        ProjectionRunner<E> runner = new ProjectionRunner<>(new DefaultProjectionService(repository), reader);
        return Objects.isNull(scheduler) ? DropwizardProjectionViewManager.create(environment, views, runner)
                : new DropwizardProjectionViewManager(scheduler, runner, views);
    }
}
