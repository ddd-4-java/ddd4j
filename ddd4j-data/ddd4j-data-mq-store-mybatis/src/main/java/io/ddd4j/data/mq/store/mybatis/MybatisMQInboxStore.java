package io.ddd4j.data.mq.store.mybatis;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.data.mq.store.mybatis.mapper.MessageMapper;
import io.ddd4j.data.mybatis.repository.MybatisStore;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQInboxStore;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Instant;
import java.util.Objects;

/**
 * 使用消费事务保存点，让重复登记不影响该事务中的其他业务写入。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MybatisMQInboxStore extends MybatisStore<MessageMapper> implements MQInboxStore {

    /**
     * 绑定与消费业务共用事务的收件箱存储。
     *
     * @param session 当前消费事务的非自动提交会话，使用 SIMPLE 或 REUSE 执行器
     */
    public MybatisMQInboxStore(SqlSession session) {
        super(null, session, MessageMapper.class);
    }

    /**
     * 沿异常链识别收件箱的唯一键冲突。
     *
     * @param failure 最初捕获的异常
     * @return 检测到重复键时为 {@code true}
     */
    private static boolean isDuplicateKey(SQLException failure) {
        return "23505".equals(failure.getSQLState())
                || ("23000".equals(failure.getSQLState()) && failure.getErrorCode() == 1062);
    }

    /**
     * 按消费者与消息标识登记首次处理。
     *
     * @param consumerId  独立去重的消费者标识
     * @param messageId   全局消息标识
     * @param processedAt 消费端登记处理完成的时间
     * @return 首次登记成功时为 {@code true}，重复消息返回 {@code false}
     */
    @Override
    public boolean recordIfAbsent(String consumerId, String messageId, Instant processedAt) {
        if (StrKit.isBlank(consumerId) || StrKit.isBlank(messageId)) {
            throw new IllegalArgumentException("consumerId and messageId must not be blank");
        }
        Objects.requireNonNull(processedAt, "processedAt must not be null");
        try {
            Connection connection = transactionConnection();
            Savepoint beforeInsert = connection.setSavepoint();
            try {
                int rows = transactionMapper().receive(consumerId, messageId, processedAt,
                        ThreadContext.get(ContextConstants.TENANT_ID));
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
}
