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
package io.ddd4j.guice.projection;

import io.ddd4j.guice.repository.GuiceInMemoryProjectionPositionRepository;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Collection;
import java.util.Collections;
import java.util.Arrays;
import io.ddd4j.core.cqrs.readmodel.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionMetrics;
import io.ddd4j.core.cqrs.readmodel.ProjectionRunInfo;
import io.ddd4j.core.cqrs.readmodel.ProjectionStatus;
import io.ddd4j.core.cqrs.readmodel.ViewScheduler.ViewScheduleHandle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 <code>GuiceViewManager</code> 在<code>schedule</code>、<code>scheduleAtFixedRate</code>、<code>getProjectionStatus</code>等操作中的行为契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class GuiceViewManagerTest {

    /**
     * 当前测试使用并负责释放的视图或认证管理器。
     */
    private final GuiceViewManager manager = new GuiceViewManager();

    /**
     * 测试结束后执行 <code>manager.stop()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void tearDown() {
        manager.stop();
    }

    /**
     * 验证<code>manager.isRunning()</code>为假，<code>manager.isRunning()</code>为真。
     */
    @Test
    void startAndStopLifecycle() {
        assertFalse(manager.isRunning());
        manager.start();
        assertTrue(manager.isRunning());
        manager.start();
        assertTrue(manager.isRunning());
        manager.stop();
        assertFalse(manager.isRunning());
        manager.stop();
        assertFalse(manager.isRunning());
        manager.close();
    }

    /**
     * 验证<code>manager.isRunning()</code>为假。
     */
    @Test
    void triggerOnceIsSafe() {
        manager.triggerOnce();
        assertFalse(manager.isRunning());
    }

    /**
     * 验证<code>manager.isRunning()</code>为真，<code>handle</code>非空，<code>handle.isActive()</code>为假。
     *
     * @throws InterruptedException 等待测试操作时被中断
     */
    @Test
    void scheduleRunsTaskAndHandleCancels() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        ViewScheduleHandle handle = manager.schedule("view-1", "0/1", runs::incrementAndGet);

        assertTrue(manager.isRunning());
        assertNotNull(handle);
        Thread.sleep(1500);
        assertTrue(runs.get() >= 1);
        assertTrue(handle.isActive());
        handle.cancel();
        assertFalse(handle.isActive());
    }

    /**
     * 验证<code>manager.isRunning()</code>为真，<code>handle</code>非空，<code>ran.await(CALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)</code>为真。
     *
     * @throws InterruptedException 等待测试操作时被中断
     */
    @Test
    void scheduleWithStarSlashNSucceeds() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        ViewScheduleHandle handle = manager.schedule("view-1b", "*/2", runs::incrementAndGet);
        assertTrue(manager.isRunning());
        assertNotNull(handle);
        Thread.sleep(2500);
        assertTrue(runs.get() >= 1);
        handle.cancel();
    }

    /**
     * 验证被测调用 抛出 <code>IllegalArgumentException.class</code>。
     */
    @Test
    void scheduleWithEmptyCronThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            manager.schedule("view-2", "", () -> {
            });
        });
    }

    /**
     * 验证被测调用 抛出 <code>IllegalArgumentException.class</code>。
     */
    @Test
    void scheduleWithInvalidCronThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            manager.schedule("view-3", "0/not-a-number", () -> {
            });
        });
    }

    /**
     * 验证<code>handle</code>非空。
     */
    @Test
    void scheduleWithPlainCronDefaultsToMinute() {
        AtomicInteger runs = new AtomicInteger();
        ViewScheduleHandle handle = manager.schedule("view-4", "* * * * *", runs::incrementAndGet);
        assertNotNull(handle);
        handle.cancel();
    }

    /**
     * 验证<code>handle</code>非空。
     */
    @Test
    void scheduleWithMinuteIntervalSucceeds() {
        AtomicInteger runs = new AtomicInteger();
        ViewScheduleHandle handle = manager.schedule("view-5", "5 * * * *", runs::incrementAndGet);
        assertNotNull(handle);
        handle.cancel();
    }

    /**
     * 验证被测调用 抛出 <code>IllegalArgumentException.class</code>。
     */
    @Test
    void scheduleWithUnsupportedCronFormatThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            manager.schedule("view-6", "0 0 2 * * ?", () -> {
            });
        });
    }

    /**
     * 验证<code>manager.isRunning()</code>为真，<code>handle</code>非空，<code>handle.isActive()</code>为假。
     *
     * @throws InterruptedException 等待测试操作时被中断
     */
    @Test
    void scheduleAtFixedRateRunsTask() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        ViewScheduleHandle handle = manager.scheduleAtFixedRate("view-7", 1, runs::incrementAndGet);

        assertTrue(manager.isRunning());
        assertNotNull(handle);
        Thread.sleep(1500);
        assertTrue(runs.get() >= 1);
        assertTrue(handle.isActive());
        handle.cancel();
        assertFalse(handle.isActive());
    }

    /**
     * 验证被测调用 抛出 <code>IllegalArgumentException.class</code>。
     */
    @Test
    void scheduleAtFixedRateWithInvalidIntervalThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            manager.scheduleAtFixedRate("view-8", 0, () -> {
            });
        });
        assertThrows(IllegalArgumentException.class, () -> {
            manager.scheduleAtFixedRate("view-9", -1, () -> {
            });
        });
    }

    // --- getProjectionStatus tests ---

    /**
     * 验证<code>first.isActive()</code>为假，<code>second.isActive()</code>为真，<code>second.isActive()</code>为假。
     */
    @Test
    void stopCancelsOutstandingHandlesAndSupportsFreshRestart() {
        ViewScheduleHandle first = manager.scheduleAtFixedRate("owned", 3600, () -> {
        });
        manager.stop();
        assertFalse(first.isActive());
        ViewScheduleHandle second = manager.scheduleAtFixedRate("owned", 3600, () -> {
        });
        assertTrue(second.isActive());
        manager.close();
        assertFalse(second.isActive());
    }

    /**
     * 验证被测调用 抛出 <code>LinkageError.class</code>，<code>scheduled.get()</code>非空，<code>managed.isRunning()</code>为假。
     */
    @Test
    void startupLinkageErrorCancelsOwnedTasksAndResetsRunningState() {
        LinkageError failure = new LinkageError("view wiring failed");
        AtomicReference<ViewScheduleHandle> scheduled = new AtomicReference<>();
        AtomicReference<ViewScheduleHandle> owned = new AtomicReference<>();
        GuiceInMemoryProjectionPositionRepository repo = new GuiceInMemoryProjectionPositionRepository();
        ProjectionRunner<Object> runner = emptyRunner(repo);

        try (GuiceViewManager managed = new GuiceViewManager(1, repo, runner,
                Arrays.asList(view("first"), view("second"))) {
            @Override
            public ViewScheduleHandle schedule(String viewName, String cron, Runnable task) {
                if ("second".equals(viewName)) {
                    throw failure;
                }
                ViewScheduleHandle first = super.schedule(viewName, cron, task);
                scheduled.set(first);
                owned.set(scheduleAtFixedRate("local", 3600, () -> {
                }));
                return first;
            }
        }) {
            assertSame(failure, assertThrows(LinkageError.class, managed::start));
            assertNotNull(scheduled.get());
            assertNotNull(owned.get());
            assertFalse(scheduled.get().isActive());
            assertFalse(owned.get().isActive());
            assertFalse(managed.isRunning());
        }
    }

    /**
     * 验证被测调用 抛出 <code>LinkageError.class</code>，<code>managed.isRunning()</code>为假，<code>cancellationAttempts.get()</code> 等于 <code>2</code>。
     */
    @Test
    void stopLinkageErrorStillCancelsOwnedTasksAndRetriesExternalHandle() {
        LinkageError failure = new LinkageError("first cancellation failed");
        AtomicInteger cancellationAttempts = new AtomicInteger();
        GuiceInMemoryProjectionPositionRepository repo = new GuiceInMemoryProjectionPositionRepository();
        ProjectionRunner<Object> runner = emptyRunner(repo);

        try (GuiceViewManager managed = new GuiceViewManager(1, repo, runner, Collections.singletonList(view("external"))) {
            @Override
            public ViewScheduleHandle schedule(String viewName, String cron, Runnable task) {
                return new ViewScheduleHandle() {
                    @Override
                    public void cancel() {
                        if (cancellationAttempts.incrementAndGet() == 1) {
                            throw failure;
                        }
                    }

                    @Override
                    public boolean isActive() {
                        return cancellationAttempts.get() < 2;
                    }
                };
            }
        }) {
            managed.start();
            ViewScheduleHandle owned = managed.scheduleAtFixedRate("local", 3600, () -> {
            });

            assertSame(failure, assertThrows(LinkageError.class, managed::stop));
            assertFalse(managed.isRunning());
            assertFalse(owned.isActive());
            assertEquals(1, cancellationAttempts.get());
            managed.close();
            assertEquals(2, cancellationAttempts.get());
        }
    }

    /**
     * 验证<code>status.streamId()</code> 等于 <code>"orders"</code>，<code>status.nextEventNumber()</code> 等于 <code>0L</code>，<code>status.lastError()</code>为空。
     */
    @Test
    void getProjectionStatus_withoutRepository_returnsBaseline() {
        manager.start();
        ProjectionStatus status = manager.getProjectionStatus("orders");

        assertEquals("orders", status.streamId());
        assertEquals(0L, status.nextEventNumber());
        assertTrue(status.running());
        assertNull(status.lastRunAt());
        assertEquals(0, status.lastEventCount());
        assertNull(status.lastError());
    }

    /**
     * 验证<code>status.streamId()</code> 等于 <code>"orders"</code>，<code>status.nextEventNumber()</code> 等于 <code>42L</code>，<code>status.lastError()</code>为空。
     */
    @Test
    void getProjectionStatus_withRepositoryAndPosition_returnsRealPosition() {
        GuiceInMemoryProjectionPositionRepository repo = new GuiceInMemoryProjectionPositionRepository();
        repo.save(new DefaultProjectionPosition("orders", 42L));

        GuiceViewManager mgr = new GuiceViewManager(2, repo);
        mgr.start();

        ProjectionStatus status = mgr.getProjectionStatus("orders");

        assertEquals("orders", status.streamId());
        assertEquals(42L, status.nextEventNumber());
        assertTrue(status.running());
        assertNull(status.lastRunAt());
        assertEquals(0, status.lastEventCount());
        assertNull(status.lastError());

        mgr.stop();
    }

    /**
     * 验证<code>status.streamId()</code> 等于 <code>"orders"</code>，<code>status.nextEventNumber()</code> 等于 <code>42L</code>，<code>status.lastError()</code> 等于 <code>"last failure"</code>。
     */
    @Test
    void getProjectionStatus_withMetrics_returnsLastRunInfo() {
        GuiceInMemoryProjectionPositionRepository repo = new GuiceInMemoryProjectionPositionRepository();
        repo.save(new DefaultProjectionPosition("orders", 42L));
        Instant lastRunAt = Instant.parse("2026-10-18T00:00:00Z");
        ProjectionMetrics metrics = new ProjectionMetrics() {
            @Override
            public Optional<ProjectionRunInfo> getLastRunInfo(String streamId) {
                return Optional.of(new ProjectionRunInfo(lastRunAt, 3, "last failure"));
            }
        };
        GuiceViewManager mgr = new GuiceViewManager(2, repo, metrics);

        ProjectionStatus status = mgr.getProjectionStatus("orders");

        assertEquals("orders", status.streamId());
        assertEquals(42L, status.nextEventNumber());
        assertEquals(lastRunAt, status.lastRunAt());
        assertEquals(3, status.lastEventCount());
        assertEquals("last failure", status.lastError());
    }

    /**
     * 验证<code>status.streamId()</code> 等于 <code>"unknown"</code>，<code>status.nextEventNumber()</code> 等于 <code>0L</code>，<code>status.running()</code>为真。
     */
    @Test
    void getProjectionStatus_withRepositoryButNoPosition_returnsZeroPosition() {
        GuiceInMemoryProjectionPositionRepository repo = new GuiceInMemoryProjectionPositionRepository();

        GuiceViewManager mgr = new GuiceViewManager(2, repo);
        mgr.start();

        ProjectionStatus status = mgr.getProjectionStatus("unknown");

        assertEquals("unknown", status.streamId());
        assertEquals(0L, status.nextEventNumber());
        assertTrue(status.running());

        mgr.stop();
    }

    /**
     * 验证<code>status.running()</code>为假。
     */
    @Test
    void getProjectionStatus_whenStopped_runningIsFalse() {
        ProjectionStatus status = manager.getProjectionStatus("orders");

        assertFalse(status.running());
    }

    /**
     * 创建 <code>new ProjectionRunner&lt;&gt;</code> 供当前测试路径调用。
     *
     * @param repository 当前测试访问的仓储实例
     * @return 当前测试使用的结果，取自 <code>new ProjectionRunner&lt;&gt;(new DefaultProjectionService(repository), (streamId,position,size,types)-&gt;EventChunk.empty(position))</code>
     */
    private static ProjectionRunner<Object> emptyRunner(GuiceInMemoryProjectionPositionRepository repository) {
        return new ProjectionRunner<>(new DefaultProjectionService(repository),
                (streamId, position, size, types) -> EventChunk.empty(position));
    }

    /**
     * 构造 <code>ProjectionView&lt;Object&gt;</code> 作为当前测试的输入或结果。
     *
     * @param name 当前测试指定的对象或属性名称
     * @return 提供给后续契约断言的 <code>ProjectionView&lt;Object&gt;</code> 结果
     */
    private static ProjectionView<Object> view(String name) {
        return new ProjectionView<Object>() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public String getCron() {
                return "0/3600";
            }

            @Override
            public Collection<String> getEventTypes() {
                return Collections.emptyList();
            }

            @Override
            public void handleEvents(Collection<Object> events) {
            }
        };
    }

}
