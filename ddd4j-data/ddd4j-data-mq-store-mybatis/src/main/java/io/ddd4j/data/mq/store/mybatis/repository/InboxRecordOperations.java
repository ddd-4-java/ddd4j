package io.ddd4j.data.mq.store.mybatis.repository;

import org.apache.ibatis.exceptions.PersistenceException;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Instant;
import java.util.function.IntSupplier;

/**
 * 使用消费事务登记消息。重复登记仅回滚本次写入，其他失败交由宿主处理。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface InboxRecordOperations {

    /**
     * 在消费者当前连接上隔离唯一键冲突。重复消息只回滚登记操作。
     *
     * @param connection 消费者事务连接
     * @param insert     在当前会话中立即执行的登记
     * @return 首次登记返回 true，重复消息返回 false
     */
    static boolean withSavepoint(Connection connection, IntSupplier insert) {
        try {
            Savepoint beforeInsert = connection.setSavepoint();
            try {
                int rows = insert.getAsInt();
                if (rows != 1) {
                    connection.rollback(beforeInsert);
                    throw new IllegalStateException("Inbox requires immediate execution, not a batch executor");
                }
            } catch (PersistenceException failure) {
                if (!(failure.getCause() instanceof SQLException) || !isDuplicateKey((SQLException) failure.getCause())) {
                    throw new IllegalStateException("Inbox registration failed", failure);
                }
                connection.rollback(beforeInsert);
                connection.releaseSavepoint(beforeInsert);
                return false;
            }
            connection.releaseSavepoint(beforeInsert);
            return true;
        } catch (SQLException failure) {
            throw new IllegalStateException("Cannot use consumer transaction", failure);
        }
    }

    /**
     * 识别 PostgreSQL 和 MySQL 的重复键状态。
     *
     * @param failure 最初捕获的异常
     * @return 检测到重复键时为 {@code true}
     */
    private static boolean isDuplicateKey(SQLException failure) {
        return "23505".equals(failure.getSQLState())
                || ("23000".equals(failure.getSQLState()) && failure.getErrorCode() == 1062);
    }

    /**
     * 登记消费者和消息标识的唯一组合。
     *
     * @param consumerId  消费者标识
     * @param messageId   全局消息标识
     * @param processedAt 消费时间
     * @param tenantId    可选的租户标识，供检索使用
     * @return 首次登记为真，已处理过的消息为假
     * @throws IllegalStateException 无法建立保存点、即时写入或识别唯一键冲突时抛出
     */
    boolean insertIfAbsent(String consumerId, String messageId, Instant processedAt, String tenantId);
}
