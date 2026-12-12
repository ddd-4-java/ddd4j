package io.ddd4j.data.mq.store.jdbc;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Supplier;

/** 区分宿主借给写入方的事务连接与派发器自行借还的短事务连接。 */
final class JdbcStoreTransactions {
    private JdbcStoreTransactions() {
    }

    @FunctionalInterface
    interface Work<T> {
        T execute(Connection connection) throws SQLException;
    }

    static <T> T participate(String operation, Supplier<Connection> currentConnection, Work<T> work) {
        Connection connection = currentConnection.get();
        try {
            if (Objects.isNull(connection) || connection.getAutoCommit()) {
                throw new IllegalStateException(operation + " requires an active JDBC transaction");
            }
            return work.execute(connection);
        } catch (SQLException failure) {
            throw new IllegalStateException(operation + " failed in the caller's JDBC transaction", failure);
        }
    }

    static <T> T independent(String operation, DataSource dataSource, Work<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.execute(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException(operation + " failed in an independent JDBC transaction", failure);
        }
    }
}
