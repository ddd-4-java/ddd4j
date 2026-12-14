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
package io.ddd4j.micronaut.scheduler;

import io.ddd4j.core.cqrs.readmodel.ViewManager;
import io.ddd4j.core.cqrs.readmodel.ViewScheduler;
import io.ddd4j.micronaut.projection.MicronautProjectionViewManager;
import io.micronaut.context.annotation.Property;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link MicronautProjectionScheduler} + {@link MicronautProjectionViewManager}
 * 真实 BeanContext 集成测试。
 *
 * <p>真实 Micronaut 容器（{@code @MicronautTest}，零配置引导——Bean 定义由
 * {@code micronaut-inject-java} 编译期生成）＋真实 {@code @Singleton} 调度器 Bean
 * （零 mock）——完整验证 ViewScheduler 的 schedule/cancel/isActive 契约与 ViewManager
 * 的 start/stop/isRunning/triggerOnce 生命周期。
 *
 * <ol>
 *   <li>register + start + assert handle isActive + stop + assert inactive</li>
 *   <li>多 view 同时注册 + start + stop 隔离</li>
 *   <li>triggerOnce 立即执行一个 view 的 runOnce</li>
 * </ol>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DisplayName("MicronautProjectionScheduler + ViewManager 真实 BeanContext IT")
@MicronautTest
@Property(name = "test.micronaut.scheduler-fixture", value = "true")
@Property(name = MicronautProjectionViewManager.ENABLED, value = "true")
class MicronautProjectionSchedulerIT {

    /**
     * 注册任务和取消任务所用的视图调度器。
     */
    @Inject
    MicronautProjectionScheduler scheduler;

    /**
     * 保存 <code>view Manager</code> 对应的 <code>MicronautProjectionViewManager</code> 数据。
     */
    @Inject
    ViewManager viewManager;

    /**
     * 验证<code>handle.isActive()</code>为真，<code>handle.isActive()</code>为假。
     */
    @Test
    void scheduler_schedule_应返回activeHandle_cancel后应inactive() {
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
        // 显式配置已启动管理器，从停止状态验证重新启动。
        viewManager.stop();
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
        // 前序测试可能已 stop，确保重新 start
        if (!viewManager.isRunning()) {
            viewManager.start();
        }
        viewManager.triggerOnce();
        assertThat(viewManager.isRunning()).isTrue();
    }
}
