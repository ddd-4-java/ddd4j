package io.ddd4j.data.r2dbc.transaction;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * 管理一个响应式事务的连接，事务结果在提交后才对下游可见。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcTransactions {
    /**
     * 为每次独立事务提供连接的工厂。
     */
    private final ConnectionFactory connectionFactory;

    /**
     * 配置独立事务取得连接的来源。
     *
     * @param connectionFactory 当前数据库的连接工厂或连接池
     */
    public R2dbcTransactions(ConnectionFactory connectionFactory) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory");
    }

    /**
     * 检查调用方提供的连接是否允许事务写入。
     *
     * @param connection 调用方提供的连接
     * @param message    误用自动提交连接时的操作提示
     */
    public static void requireTransaction(Connection connection, String message) {
        if (connection.isAutoCommit()) {
            throw new IllegalStateException(message);
        }
    }

    /**
     * 每次订阅独立借用连接。正常结束提交，异常和取消回滚，三条路径都释放连接。
     *
     * @param work 使用同一连接完成的业务工作
     * @param <T>  提交后返回的结果类型
     * @return 事务执行结果
     */
    public <T> Mono<T> execute(Function<Connection, Mono<T>> work) {
        return execute(null, work);
    }

    /**
     * 使用独立连接执行事件追加或消息派发，不接管已经关闭自动提交的宿主事务。
     *
     * @param operation 用于报告事务冲突的操作名
     * @param work      同一连接上的存储操作
     * @param <T>       提交后返回的结果类型
     * @return 包含提交和清理的响应式操作
     */
    public <T> Mono<T> executeIndependent(String operation, Function<Connection, Mono<T>> work) {
        return execute(Objects.requireNonNull(operation, "operation"), work);
    }

    /**
     * 为单次订阅管理连接、事务和结束时的资源清理。
     *
     * @param <T>       响应式操作发出的结果类型
     * @param operation 用于标识事务用途的操作名
     * @param work      使用当前连接执行的响应式事务操作
     * @return 业务操作的结果或失败信号
     */
    private <T> Mono<T> execute(String operation, Function<Connection, Mono<T>> work) {
        Objects.requireNonNull(work, "work");
        return Mono.usingWhen(Mono.defer(() -> Mono.from(connectionFactory.create())).map(TransactionConnection::new),
                transaction -> prepare(transaction, operation)
                        .then(Mono.defer(() -> Mono.from(transaction.connection.beginTransaction())))
                        .then(Mono.defer(() -> work.apply(transaction.connection)))
                        // 提交留在可取消的工作链中，空结果也要提交。取消提交时仍会进入回滚路径。
                        .map(Optional::of).defaultIfEmpty(Optional.empty())
                        .flatMap(result -> Mono.from(transaction.connection.commitTransaction()).thenReturn(result))
                        .flatMap(Mono::justOrEmpty),
                this::restoreAndClose,
                (transaction, failure) -> rollbackAndClose(transaction).onErrorResume(cleanupFailure -> {
                    failure.addSuppressed(cleanupFailure);
                    return Mono.empty();
                }),
                this::rollbackAndClose);
    }

    /**
     * 根据事务用途检查连接初始状态并开启事务。
     *
     * @param transaction 保存连接及初始提交模式的事务状态
     * @param operation   用于标识事务用途的操作名
     * @return 事务准备完成或失败的信号
     */
    private Mono<Void> prepare(TransactionConnection transaction, String operation) {
        if (Objects.nonNull(operation) && !transaction.originalAutoCommit) {
            return Mono.error(new IllegalStateException(operation + " must run in an independent short transaction"));
        }
        transaction.owned = true;
        return transaction.originalAutoCommit
                ? Mono.defer(() -> Mono.from(transaction.connection.setAutoCommit(false)))
                : Mono.empty();
    }

    /**
     * 回滚失败或取消的事务并释放连接。
     *
     * @param transaction 保存连接及初始提交模式的事务状态
     * @return 回滚和释放连接的终止信号
     */
    private Mono<Void> rollbackAndClose(TransactionConnection transaction) {
        if (!transaction.owned) {
            return close(transaction.connection);
        }
        return Mono.defer(() -> Mono.from(transaction.connection.rollbackTransaction()))
                .onErrorResume(failure -> failAfterCleanup(failure, close(transaction.connection)))
                .then(restoreAndClose(transaction));
    }

    /**
     * 恢复连接的自动提交设置并归还连接。
     *
     * @param transaction 保存连接及初始提交模式的事务状态
     * @return 连接清理的终止信号
     */
    private Mono<Void> restoreAndClose(TransactionConnection transaction) {
        Connection connection = transaction.connection;
        Mono<Void> restore = transaction.originalAutoCommit
                ? Mono.defer(() -> Mono.from(connection.setAutoCommit(true)))
                : Mono.empty();
        return restore.onErrorResume(failure -> failAfterCleanup(failure, close(connection))).then(close(connection));
    }

    /**
     * 在订阅时关闭本次取得的连接。
     *
     * @param connection 本次操作使用的数据库连接
     * @return 驱动返回的关闭信号
     */
    private Mono<Void> close(Connection connection) {
        return Mono.defer(() -> Mono.from(connection.close()));
    }

    /**
     * 清理资源后传播原始失败，并将清理异常附加到原异常。
     *
     * @param failure 最初捕获的异常
     * @param cleanup 失败后需要完成的清理操作
     * @return 保留初始原因的失败信号
     */
    private Mono<Void> failAfterCleanup(Throwable failure, Mono<Void> cleanup) {
        return cleanup.onErrorResume(cleanupFailure -> {
            failure.addSuppressed(cleanupFailure);
            return Mono.empty();
        }).then(Mono.error(failure));
    }

    /**
     * 跟踪本次操作使用的连接、原始自动提交状态以及事务所有权。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TransactionConnection {
        /**
         * 当前操作从连接工厂取得的连接。
         */
        private final Connection connection;
        /**
         * 借入连接时的自动提交状态，归还前据此恢复。
         */
        private final boolean originalAutoCommit;
        /**
         * 当前事务是否由本次操作开启并负责结束。
         */
        private boolean owned;

        /**
         * 接管本次操作的连接并记录原始自动提交设置。
         *
         * @param connection 本次操作使用的数据库连接
         */
        private TransactionConnection(Connection connection) {
            this.connection = connection;
            this.originalAutoCommit = connection.isAutoCommit();
        }
    }
}
