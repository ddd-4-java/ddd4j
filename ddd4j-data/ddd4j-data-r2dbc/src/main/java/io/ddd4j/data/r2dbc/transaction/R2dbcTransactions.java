package io.ddd4j.data.r2dbc.transaction;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.function.Function;

/** 管理一个响应式事务的连接，事务结果在提交后才对下游可见。 */
public final class R2dbcTransactions {
    private final ConnectionFactory connectionFactory;

    /**
     * @param connectionFactory 当前数据库的连接工厂或连接池
     */
    public R2dbcTransactions(ConnectionFactory connectionFactory) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory");
    }

    /**
     * 每次订阅独立借用连接。正常结束提交，异常和取消回滚，三条路径都释放连接。
     *
     * @param work 使用同一连接完成的业务工作
     * @param <T> 提交后返回的结果类型
     * @return 事务执行结果
     */
    public <T> Mono<T> execute(Function<Connection, Mono<T>> work) {
        Objects.requireNonNull(work, "work");
        return Mono.usingWhen(Mono.defer(() -> Mono.from(connectionFactory.create())).map(TransactionConnection::new),
                transaction -> disableAutoCommit(transaction)
                        .then(Mono.defer(() -> Mono.from(transaction.connection.beginTransaction())))
                        .then(Mono.defer(() -> work.apply(transaction.connection))),
                this::commitAndClose,
                (transaction, failure) -> rollbackAndClose(transaction).onErrorResume(cleanupFailure -> {
                    failure.addSuppressed(cleanupFailure);
                    return Mono.empty();
                }),
                this::rollbackAndClose);
    }

    private Mono<Void> disableAutoCommit(TransactionConnection transaction) {
        return transaction.originalAutoCommit
                ? Mono.defer(() -> Mono.from(transaction.connection.setAutoCommit(false)))
                : Mono.empty();
    }

    private Mono<Void> commitAndClose(TransactionConnection transaction) {
        return Mono.defer(() -> Mono.from(transaction.connection.commitTransaction()))
                .onErrorResume(failure -> failAfterCleanup(failure, rollbackAndClose(transaction)))
                .then(restoreAndClose(transaction));
    }

    private Mono<Void> rollbackAndClose(TransactionConnection transaction) {
        return Mono.defer(() -> Mono.from(transaction.connection.rollbackTransaction()))
                .onErrorResume(failure -> failAfterCleanup(failure, close(transaction.connection)))
                .then(restoreAndClose(transaction));
    }

    private Mono<Void> restoreAndClose(TransactionConnection transaction) {
        Connection connection = transaction.connection;
        Mono<Void> restore = transaction.originalAutoCommit
                ? Mono.defer(() -> Mono.from(connection.setAutoCommit(true)))
                : Mono.empty();
        return restore.onErrorResume(failure -> failAfterCleanup(failure, close(connection))).then(close(connection));
    }

    private Mono<Void> close(Connection connection) {
        return Mono.defer(() -> Mono.from(connection.close()));
    }

    private Mono<Void> failAfterCleanup(Throwable failure, Mono<Void> cleanup) {
        return cleanup.onErrorResume(cleanupFailure -> {
            failure.addSuppressed(cleanupFailure);
            return Mono.empty();
        }).then(Mono.error(failure));
    }

    private static final class TransactionConnection {
        private final Connection connection;
        private final boolean originalAutoCommit;

        private TransactionConnection(Connection connection) {
            this.connection = connection;
            this.originalAutoCommit = connection.isAutoCommit();
        }
    }
}
