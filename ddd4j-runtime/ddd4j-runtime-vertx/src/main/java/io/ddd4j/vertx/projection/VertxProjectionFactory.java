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
package io.ddd4j.vertx.projection;

import io.ddd4j.core.cqrs.readmodel.DefaultProjectionService;
import io.ddd4j.core.cqrs.readmodel.EventChunkReader;
import io.ddd4j.core.cqrs.readmodel.InMemoryProjectionPositionRepository;
import io.ddd4j.core.cqrs.readmodel.NoopEventChunkReader;
import io.ddd4j.core.cqrs.readmodel.ProjectionPositionRepository;
import io.ddd4j.core.cqrs.readmodel.ProjectionRunner;
import io.ddd4j.core.cqrs.readmodel.ProjectionView;
import io.ddd4j.core.cqrs.readmodel.ViewScheduler;
import io.vertx.core.Vertx;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 在发布 SPI 或创建定时任务之前校验真实的事件来源和持久位置，区分调度器所有权。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class VertxProjectionFactory {

    /**
     * 投影服务通过静态工厂方法装配。
     */
    private VertxProjectionFactory() {
    }

    /**
     * 使用管理器持有的调度器，Vert.x 实例仍由应用管理。
     *
     * @param <E>        事件类型
     * @param vertx      应用提供的 Vert.x
     * @param repository 持久位置仓储
     * @param reader     事件来源
     * @param views      投影视图
     * @return 尚未启动的视图管理器
     */
    public static <E> VertxProjectionViewManager owned(Vertx vertx, ProjectionPositionRepository repository,
                                                       EventChunkReader<E> reader, Collection<? extends ProjectionView<E>> views) {
        ProjectionRunner<E> runner = projectionRunner(repository, reader);
        return VertxProjectionViewManager.create(vertx, snapshot(views), runner);
    }

    /**
     * 使用应用借出的调度器，停止时仅撤销当前视图的任务。
     *
     * @param <E>        事件类型
     * @param scheduler  调用方持有的调度器
     * @param repository 持久位置仓储
     * @param reader     事件来源
     * @param views      投影视图
     * @return 尚未启动的视图管理器
     */
    public static <E> VertxProjectionViewManager borrowed(ViewScheduler scheduler, ProjectionPositionRepository repository,
                                                          EventChunkReader<E> reader, Collection<? extends ProjectionView<E>> views) {
        ProjectionRunner<E> runner = projectionRunner(repository, reader);
        Objects.requireNonNull(scheduler, "Explicit projection requires a scheduler");
        return new VertxProjectionViewManager(scheduler, runner, snapshot(views));
    }

    /** 校验每个视图后保存不可变快照，防止装配后修改原集合。 */
    private static List<ProjectionView<?>> snapshot(Collection<? extends ProjectionView<?>> views) {
        List<ProjectionView<?>> snapshot = new ArrayList<>(views);
        snapshot.forEach(view -> Objects.requireNonNull(view, "view must not be null"));
        return Collections.unmodifiableList(snapshot);
    }

    /**
     * 将事件读取端口与共享投影执行服务装配为运行器。
     *
     * @param <E>        当前容器处理的组件或事件类型
     * @param repository 保存并读取投影检查点的仓储
     * @param reader     从事件源按位点分批读取事件的组件
     * @return 执行已注册投影视图的投影运行器
     */
    private static <E> ProjectionRunner<E> projectionRunner(ProjectionPositionRepository repository,
                                                            EventChunkReader<E> reader) {
        Objects.requireNonNull(repository, "Explicit projection requires a position repository");
        Objects.requireNonNull(reader, "Explicit projection requires an event reader");
        if (repository instanceof InMemoryProjectionPositionRepository || reader instanceof NoopEventChunkReader<?>) {
            throw new IllegalArgumentException("Explicit durable projection requires a real reader and persistent repository");
        }
        return new ProjectionRunner<>(new DefaultProjectionService(repository), reader);
    }
}
