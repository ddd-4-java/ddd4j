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
package io.ddd4j.core.cqrs.readmodel;

import io.ddd4j.kit.lang.CollKit;
import io.ddd4j.kit.lang.StrKit;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 增量投影运行器。
 *
 * <p>封装通用投影流程：读取当前位置、拉取事件块、执行业务投影、推进位置。
 * 框架适配层只需要负责调度、事务和 Bean 装配。
 *
 * <p><b>异常暴露</b></p>
 * <p>{@link #runAll} 保持失败即传播；{@link #runAllIsolated} 在视图间隔离异常，且对连续失败计数：
 * <ul>
 *   <li>单次失败 → WARN 级日志；视图状态由 {@link ProjectionMetrics#getLastRunInfo} 暴露</li>
 *   <li>同一视图连续失败达到 {@link #CONSECUTIVE_FAILURE_THRESHOLD}（默认 5）→ ERROR 级日志 + 发出
 *       {@link ProjectionMetrics#onCircuitOpened(String, int)} 熔断信号，外部可据此触发告警</li>
 *   <li>视图恢复一次成功即重置计数</li>
 * </ul>
 *
 * @param <E> 事件类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public class ProjectionRunner<E> {

    /**
     * 同一视图连续失败触发熔断信号的阈值。
     */
    public static final int CONSECUTIVE_FAILURE_THRESHOLD = 5;

    /**
     * 应用投影事件及维护检查点的共享服务。
     */
    private final ProjectionService projectionService;

    /**
     * 按位点分块读取事件的投影组件。
     */
    private final EventChunkReader<E> chunkReader;

    /**
     * 接收投影执行结果和处理耗时的指标组件。
     */
    private final ProjectionMetrics metrics;

    /**
     * 可选的视图与检查点条件提交器；为空时保留原 ProjectionService 兼容路径。
     */
    private final ProjectionCommitter projectionCommitter;

    // 同一运行器内按检查点标识互斥；不替代跨实例锁或数据库事务。
    /**
     * 按检查点标识限制同一执行器内同一流并行运行。
     */
    private final Set<String> runningStreams = ConcurrentHashMap.newKeySet();

    /**
     * 视图名 → 连续失败计数（视图恢复成功后清零）。
     */
    private final ConcurrentMap<String, AtomicInteger> consecutiveFailures = new ConcurrentHashMap<>();

    /**
     * 构造投影运行器（无指标采集）。
     *
     * @param projectionService 投影位置服务
     * @param chunkReader       事件块读取器
     */
    public ProjectionRunner(ProjectionService projectionService, EventChunkReader<E> chunkReader) {
        this(projectionService, chunkReader, NoopProjectionMetrics.INSTANCE);
    }

    /**
     * 构造投影运行器（带可选指标采集）。
     *
     * @param projectionService 投影位置服务
     * @param chunkReader       事件块读取器
     * @param metrics           投影指标回调；为 null 时使用 {@link NoopProjectionMetrics#INSTANCE}
     */
    public ProjectionRunner(ProjectionService projectionService, EventChunkReader<E> chunkReader,
                            ProjectionMetrics metrics) {
        this(projectionService, chunkReader, metrics, null);
    }

    /**
     * 构造支持条件提交的投影运行器。
     *
     * @param projectionService   投影位置服务
     * @param chunkReader         事件块读取器
     * @param metrics             投影指标回调；为 null 时使用 Noop
     * @param projectionCommitter 视图与检查点条件提交器；为 null 时保留兼容路径
     */
    public ProjectionRunner(ProjectionService projectionService, EventChunkReader<E> chunkReader,
                            ProjectionMetrics metrics, ProjectionCommitter projectionCommitter) {
        this.projectionService = Objects.requireNonNull(projectionService, "projectionService must not be null");
        this.chunkReader = Objects.requireNonNull(chunkReader, "chunkReader must not be null");
        this.metrics = (Objects.nonNull(metrics) ? metrics : NoopProjectionMetrics.INSTANCE);
        this.projectionCommitter = projectionCommitter;
    }

    /**
     * 运行单个视图的一次增量投影。
     *
     * @param view 投影视图
     * @return 本次读取出的事件块
     * @throws IllegalStateException 同一运行器中该流已有执行，调用方可稍后重试
     */
    public EventChunk<E> runOnce(ProjectionView<E> view) {
        ProjectionView<E> projectionView = validateView(view);
        String streamId = projectionView.getStreamId();
        if (!runningStreams.add(streamId)) {
            throw new IllegalStateException("Projection already running for stream: " + streamId);
        }
        long startNanos = System.nanoTime();
        try {
            metrics.onRunStarted(streamId);
            long previousPosition = projectionService.readProjectionPosition(streamId);
            EventChunk<E> chunk = chunkReader.read(
                    streamId,
                    previousPosition,
                    projectionView.getChunkSize(),
                    projectionView.getEventTypes()
            );
            EventChunk<E> safeChunk = Objects.requireNonNull(chunk, "chunkReader must not return null");
            long positionAdvance = 0;
            if (Objects.nonNull(projectionCommitter)) {
                ProjectionCommitResult commitResult = projectionCommitter.commit(
                        streamId, previousPosition, safeChunk.getNextEventNumber(), () -> {
                            if (safeChunk.hasEvents()) {
                                projectionView.handleEvents(safeChunk.getEvents());
                            }
                        });
                if (Objects.isNull(commitResult)) {
                    throw new IllegalStateException("projectionCommitter must not return null");
                }
                if (commitResult == ProjectionCommitResult.FAILED) {
                    throw new IllegalStateException("Projection commit failed for stream: " + streamId);
                }
                if (commitResult == ProjectionCommitResult.COMMITTED
                        && safeChunk.getNextEventNumber() > previousPosition) {
                    positionAdvance = safeChunk.getNextEventNumber() - previousPosition;
                }
            } else {
                if (safeChunk.hasEvents()) {
                    projectionView.handleEvents(safeChunk.getEvents());
                }
                if (safeChunk.getNextEventNumber() > previousPosition) {
                    positionAdvance = safeChunk.getNextEventNumber() - previousPosition;
                    projectionService.updateProjectionPosition(streamId, safeChunk.getNextEventNumber());
                }
            }
            long durationNanos = System.nanoTime() - startNanos;
            metrics.onRunCompleted(streamId, safeChunk.getEvents().size(), durationNanos, positionAdvance);
            return safeChunk;
        } catch (RuntimeException ex) {
            metrics.onRunFailed(streamId, ex);
            throw ex;
        } finally {
            runningStreams.remove(streamId);
        }
    }

    /**
     * 查询共享执行状态，运行标志仅表示本运行器中该流正在执行。
     *
     * @param streamId 检查点标识
     * @return 包含当前持久位置的状态快照；不是分布式锁状态
     */
    public ProjectionStatus getProjectionStatus(String streamId) {
        Objects.requireNonNull(streamId, "streamId must not be null");
        long position = projectionService.readProjectionPosition(streamId);
        boolean running = runningStreams.contains(streamId);
        return metrics.getLastRunInfo(streamId)
                .map(info -> new ProjectionStatus(streamId, position, running,
                        info.getLastRunAt(), info.getLastEventCount(), info.getLastError()))
                .orElseGet(() -> new ProjectionStatus(streamId, position, running, null, 0, null));
    }

    /**
     * 运行多个视图的一次增量投影，遇到异常立即向调用方传播。
     *
     * @param views 投影视图集合
     */
    public void runAll(Collection<? extends ProjectionView<E>> views) {
        if (CollKit.isEmpty(views)) {
            return;
        }
        for (ProjectionView<E> view : views) {
            runOnce(view);
        }
    }

    /**
     * 运行多个视图的一次增量投影，并隔离单个视图失败。
     *
     * <p>连续失败次数通过 {@link ProjectionMetrics#getLastRunInfo}（按 streamId）查询；
     * 同一 stream 连续 {@value #CONSECUTIVE_FAILURE_THRESHOLD} 次失败后，发出
     * {@link ProjectionMetrics#onCircuitOpened(String, int)} 信号。
     *
     * @param views 投影视图集合
     */
    public void runAllIsolated(Collection<? extends ProjectionView<E>> views) {
        if (CollKit.isEmpty(views)) {
            return;
        }
        for (ProjectionView<E> view : views) {
            String viewName = view.getName();
            try {
                runOnce(view);
                // 成功则重置连续失败计数
                consecutiveFailures.remove(viewName);
            } catch (RuntimeException ex) {
                AtomicInteger counter = consecutiveFailures.computeIfAbsent(viewName, k -> new AtomicInteger());
                int failures = counter.incrementAndGet();
                if (failures >= CONSECUTIVE_FAILURE_THRESHOLD && failures % CONSECUTIVE_FAILURE_THRESHOLD == 0) {
                    try {
                        metrics.onCircuitOpened(viewName, failures);
                    } catch (RuntimeException callbackFailure) {
                        log.warn("Projection circuit callback failed for view {}", viewName, callbackFailure);
                    }
                }
            }
        }
    }

    /**
     * 在运行前检查视图及其事件流名称。
     *
     * @param view 请求执行的投影视图
     * @return 校验通过的投影视图
     */
    private ProjectionView<E> validateView(ProjectionView<E> view) {
        ProjectionView<E> projectionView = Objects.requireNonNull(view, "view must not be null");
        if (StrKit.isBlank(projectionView.getName())) {
            throw new IllegalArgumentException("view name must not be blank");
        }
        if (StrKit.isBlank(projectionView.getStreamId())) {
            throw new IllegalArgumentException("view streamId must not be blank");
        }
        if (projectionView.getChunkSize() <= 0) {
            throw new IllegalArgumentException("view chunkSize must be positive");
        }
        return projectionView;
    }
}
