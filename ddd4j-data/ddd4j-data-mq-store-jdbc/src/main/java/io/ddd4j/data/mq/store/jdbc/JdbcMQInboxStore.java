package io.ddd4j.data.mq.store.jdbc;

import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.mq.delivery.MQInboxStore;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/** 在消费方的 JDBC 事务中登记消息，以数据库唯一约束仲裁并发消费。 */
public final class JdbcMQInboxStore implements MQInboxStore {
    private final Supplier<Connection> currentConnection;

    /**
     * @param currentConnection 返回本次消费已经开启的业务事务连接，连接生命周期归宿主
     */
    public JdbcMQInboxStore(Supplier<Connection> currentConnection) {
        this.currentConnection = Objects.requireNonNull(currentConnection, "currentConnection must not be null");
    }

    @Override
    public boolean recordIfAbsent(String consumerId, String messageId, Instant processedAt) {
        if (StrKit.isBlank(consumerId) || StrKit.isBlank(messageId)) {
            throw new IllegalArgumentException("consumerId and messageId must not be blank");
        }
        Objects.requireNonNull(processedAt, "processedAt must not be null");
        return JdbcStoreTransactions.participate("recordIfAbsent", currentConnection, connection -> {
            // PostgreSQL 的唯一键冲突会中止当前事务。回滚到插入前的保存点可保留调用方已有写入。
            Savepoint beforeInsert = connection.setSavepoint();
            try (PreparedStatement insert = connection.prepareStatement(
                    "insert into ddd4j_mq_inbox (consumer_id, msg_id, processed_time, tenant_id) values (?, ?, ?, ?)")) {
                insert.setString(1, consumerId);
                insert.setString(2, messageId);
                insert.setTimestamp(3, Timestamp.from(processedAt));
                insert.setString(4, ThreadContext.get(ContextConstants.TENANT_ID));
                insert.executeUpdate();
            } catch (SQLException failure) {
                if (!isDuplicateKey(failure)) {
                    throw failure;
                }
                connection.rollback(beforeInsert);
                connection.releaseSavepoint(beforeInsert);
                return false;
            }
            connection.releaseSavepoint(beforeInsert);
            return true;
        });
    }

    private static boolean isDuplicateKey(SQLException failure) {
        return "23505".equals(failure.getSQLState())
                || ("23000".equals(failure.getSQLState()) && failure.getErrorCode() == 1062);
    }
}
