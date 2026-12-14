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
package io.ddd4j.data.projection.r2dbc;

import io.ddd4j.core.cqrs.readmodel.ProjectionCommitResult;
import io.ddd4j.core.cqrs.readmodel.ProjectionConcurrentModificationException;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.function.Function;

/**
 * 使用同一 R2DBC 连接和事务提交投影视图与检查点，全程不阻塞响应式线程。
 *
 * <p>视图回调收到当前事务连接，必须使用该连接更新关系型视图。旧位置已推进时不执行
 * 回调；回调后条件更新失败时抛出并发异常并回滚视图和检查点。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcProjectionCommitter {

    /**
     * 区分尚未建立的检查点与合法起始位置的哨兵值。
     */
    private static final long MISSING_POSITION = -1L;

    /**
     * 为每次独立事务提供连接的工厂。
     */
    private final ConnectionFactory connectionFactory;

    /**
     * 创建响应式投影提交器。
     *
     * @param connectionFactory R2DBC 连接工厂，可为连接池实现
     */
    public R2dbcProjectionCommitter(ConnectionFactory connectionFactory) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory must not be null");
    }

    /**
     * 在旧位置仍有效时，于同一事务内执行视图工作并推进检查点。
     *
     * @param streamId         投影流标识
     * @param expectedPosition 读取事件块之前的检查点
     * @param nextPosition     当前事件块给出的下一检查点
     * @param viewWork         使用当前事务连接更新视图的响应式工作
     * @return 已提交或已被其他实例取代的结果；失败以错误信号传播
     */
    public Mono<ProjectionCommitResult> commit(String streamId, long expectedPosition, long nextPosition,
                                               Function<Connection, Mono<Void>> viewWork) {
        Objects.requireNonNull(streamId, "streamId must not be null");
        Objects.requireNonNull(viewWork, "viewWork must not be null");
        if (expectedPosition < 0L || nextPosition < 0L) {
            throw new IllegalArgumentException("projection positions must not be negative");
        }
        return Mono.usingWhen(
                connectionFactory.create(),
                connection -> Mono.from(connection.beginTransaction())
                        .then(readPosition(connection, streamId))
                        .flatMap(current -> {
                            if (superseded(current, expectedPosition)) {
                                return Mono.just(ProjectionCommitResult.SUPERSEDED);
                            }
                            return Mono.defer(() -> viewWork.apply(connection))
                                    .then(advance(connection, streamId, expectedPosition, nextPosition, current))
                                    .thenReturn(ProjectionCommitResult.COMMITTED);
                        })
                        .flatMap(result -> Mono.from(connection.commitTransaction()).thenReturn(result)),
                connection -> Mono.from(connection.close()),
                (connection, error) -> rollbackAndClose(connection),
                this::rollbackAndClose);
    }

    /**
     * 检查当前检查点与批次起点是否一致。
     *
     * @param current          已读出的检查点位置，缺失时使用内部哨兵值
     * @param expectedPosition 本批次开始时的期望位置
     * @return 检查点已偏移或缺失且批次并非从零开始时为 {@code true}
     */
    private boolean superseded(long current, long expectedPosition) {
        return current == MISSING_POSITION ? expectedPosition != 0L : current != expectedPosition;
    }

    /**
     * 在投影事务内读取流的下一个事件号。
     *
     * @param connection 本次操作使用的数据库连接
     * @param streamId   投影流标识
     * @return 已保存的位置，缺少记录时返回内部哨兵值
     */
    private Mono<Long> readPosition(Connection connection, String streamId) {
        return Mono.from(connection.createStatement(
                                "select next_event_number from ddd4j_projection_position where stream_id=$1")
                        .bind(0, streamId)
                        .execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class))))
                .defaultIfEmpty(MISSING_POSITION);
    }

    /**
     * 依据读取到的位置创建检查点或按期望位置条件更新。
     *
     * @param connection       本次操作使用的数据库连接
     * @param streamId         投影流标识
     * @param expectedPosition 本批次开始时的期望位置
     * @param nextPosition     提交成功后下一个待读位置
     * @param current          已读出的检查点位置，缺失时使用内部哨兵值
     * @return 检查点写入的完成或失败信号
     */
    private Mono<Void> advance(Connection connection, String streamId, long expectedPosition,
                               long nextPosition, long current) {
        if (current == MISSING_POSITION) {
            return execute(connection, "insert into ddd4j_projection_position "
                            + "(stream_id, next_event_number) values ($1, $2)",
                    statement -> statement.bind(0, streamId).bind(1, nextPosition)).then();
        }
        if (nextPosition <= current) {
            return Mono.empty();
        }
        return execute(connection, "update ddd4j_projection_position set next_event_number=$1 "
                        + "where stream_id=$2 and next_event_number=$3",
                statement -> statement.bind(0, nextPosition).bind(1, streamId).bind(2, expectedPosition))
                .flatMap(updated -> {
                    if (updated != 1L) {
                        return Mono.error(new ProjectionConcurrentModificationException(streamId, expectedPosition));
                    }
                    return Mono.empty();
                });
    }

    /**
     * 绑定参数并执行一条更新语句。
     *
     * @param connection 本次操作使用的数据库连接
     * @param sql        要执行的参数化语句
     * @param binder     负责绑定语句参数的回调
     * @return 数据库报告的影响行数
     */
    private Mono<Long> execute(Connection connection, String sql,
                               Function<io.r2dbc.spi.Statement, io.r2dbc.spi.Statement> binder) {
        return Mono.from(binder.apply(connection.createStatement(sql)).execute())
                .flatMap(result -> Mono.from(result.getRowsUpdated()));
    }

    /**
     * 回滚失败或取消的事务并释放连接。
     *
     * @param connection 本次操作使用的数据库连接
     * @return 回滚和释放连接的终止信号
     */
    private Mono<Void> rollbackAndClose(Connection connection) {
        return Mono.defer(() -> Mono.from(connection.rollbackTransaction()))
                .onErrorResume(ignored -> Mono.empty())
                .then(Mono.defer(() -> Mono.from(connection.close())));
    }
}
