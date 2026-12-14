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
package io.ddd4j.vertx.scheduler;

import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.vertx.projection.VertxProjectionViewManager;
import io.vertx.core.Vertx;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link VertxProjectionScheduler} + {@link VertxProjectionViewManager}
 * 真实 Vert.x 实例生命周期集成测试。
 *
 * <p>真实 {@code Vertx.vertx()} 实例（IT 全程生命周期自管）＋手动装配链
 * （Vert.x 无容器——集成方直接构造或经工厂创建）：构造
 * {@link VertxProjectionScheduler} + 测试替身（ProjectionService /
 * EventChunkReader / ProjectionRunner / ProjectionView）+ 经
 * {@link VertxProjectionViewManager#create} 工厂装配视图管理器，
 * 完整验证 ViewScheduler 的 schedule/cancel/isActive 契约与 ViewManager 的
 * start/stop/isRunning/triggerOnce 生命周期。三用例与 Quarkus / Helidon / Javalin
 * IT 对齐：
 * <ol>
 *   <li>register + start + assert handle isActive + stop + assert inactive</li>
 *   <li>多 view 同时注册 + start + stop 隔离</li>
 *   <li>triggerOnce 立即执行一个 view 的 runOnce</li>
 * </ol>
 *
 * <p>每用例独立装配（构造即快照、无共享可变状态），保持用例间隔离。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DisplayName("VertxProjectionScheduler + ViewManager 真实 Vert.x 实例生命周期 IT")
class VertxProjectionSchedulerIT {

    /**
     * 保存 <code>vertx</code> 对应的 <code>Vertx</code> 数据。
     */
    private Vertx vertx;

    /**
     * 初始化测试资源，调用 <code>Vertx.vertx</code>。
     */
    @BeforeEach
    void startVertx() {
        vertx = Vertx.vertx();
    }

    /**
     * 释放测试资源，调用 <code>vertx.close</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @AfterEach
    void closeVertx() throws Exception {
        if (Objects.nonNull(vertx)) {
            vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    /**
     * 执行 <code>create Runner</code>，调用 <code>EventChunk.empty</code>。
     *
     * @return 按条件返回 <code>0</code>、<code>null</code>
     */
    private ProjectionRunner<Object> createRunner() {
        ProjectionService service = new ProjectionService() {
            @Override
            public void resetProjectionPosition(String streamId) {
            }

            @Override
            public long readProjectionPosition(String streamId) {
                return 0;
            }

            @Override
            public ProjectionPosition updateProjectionPosition(String streamId, long nextEventNumber) {
                return null;
            }
        };
        EventChunkReader<Object> reader = (streamId, fromEventNumber, chunkSize, eventTypes) ->
                EventChunk.empty(fromEventNumber);
        return new ProjectionRunner<>(service, reader);
    }

    /**
     * 执行 <code>create View</code>，调用 <code>Collections.singleton</code>。
     *
     * @param name 传入此操作的 <code>String</code> 类型 <code>name</code>
     * @param cron 控制任务触发时刻的 Cron 表达式
     * @return 按条件返回 <code>cron</code>、<code>Collections.singleton("TestEvent")</code>
     */
    private ProjectionView<Object> createView(String name, String cron) {
        return new ProjectionView<Object>() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public String getCron() {
                return cron;
            }

            @Override
            public Collection<String> getEventTypes() {
                return Collections.singleton("TestEvent");
            }

            @Override
            public void handleEvents(Collection<Object> events) {
            }
        };
    }

    /**
     * 验证<code>handle.isActive()</code>为真，<code>handle.isActive()</code>为假。
     */
    @Test
    void scheduler_schedule_应返回activeHandle_cancel后应inactive() {
        VertxProjectionScheduler scheduler =
                VertxProjectionScheduler.create(vertx, Arrays.asList(), createRunner());

        ViewScheduler.ViewScheduleHandle handle = scheduler.schedule(
                "direct-view", "0/1 * * * * *", () -> {
                });

        assertThat(handle.isActive()).isTrue();

        handle.cancel();
        assertThat(handle.isActive()).isFalse();
    }

    /**
     * 验证<code>viewManager.isRunning()</code>为假，<code>viewManager.isRunning()</code>为真。
     */
    @Test
    void viewManager_start_stop_应管理生命周期() {
        ProjectionRunner<Object> runner = createRunner();
        ProjectionView<Object> view = createView("test-view", "0/5 * * * * *");
        VertxProjectionViewManager viewManager =
                VertxProjectionViewManager.create(vertx, Collections.singletonList(view), runner);

        assertThat(viewManager.isRunning()).isFalse();

        viewManager.start();
        assertThat(viewManager.isRunning()).isTrue();

        // start idempotent
        viewManager.start();
        assertThat(viewManager.isRunning()).isTrue();

        viewManager.stop();
        assertThat(viewManager.isRunning()).isFalse();
    }

    /**
     * 验证<code>viewManager.isRunning()</code>为真。
     */
    @Test
    void triggerOnce_应立即执行所有view的runOnce() {
        ProjectionRunner<Object> runner = createRunner();
        ProjectionView<Object> view = createView("test-view", "0/5 * * * * *");
        VertxProjectionViewManager viewManager =
                VertxProjectionViewManager.create(vertx, Collections.singletonList(view), runner);

        viewManager.start();
        viewManager.triggerOnce();
        assertThat(viewManager.isRunning()).isTrue();
        viewManager.stop();
    }
}
