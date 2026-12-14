package io.ddd4j.data.mq.store.mybatis;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.data.mq.store.mybatis.mapper.InboxRecordMapper;
import io.ddd4j.data.mq.store.mybatis.repository.InboxRecordOperations;
import io.ddd4j.data.mq.store.mybatis.repository.impl.MybatisInboxRecordRepositoryImpl;
import io.ddd4j.data.mybatis.transaction.MybatisTransactions;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQInboxStore;
import org.apache.ibatis.session.SqlSession;

import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;

/**
 * 使用消费事务保存点，让重复登记不影响该事务中的其他业务写入。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MybatisMQInboxStore implements MQInboxStore {

    /**
     * 绑定消费会话的去重仓储。
     */
    private final InboxRecordOperations repository;

    /**
     * 绑定与消费业务共用事务的收件箱存储。
     *
     * @param session 当前消费事务的非自动提交会话，使用 SIMPLE 或 REUSE 执行器
     */
    public MybatisMQInboxStore(SqlSession session) {
        this(session, MybatisInboxRecordRepositoryImpl::new);
    }

    /**
     * 不改变会话所有权，仅选择当前框架的记录仓储。
     *
     * @param session      业务事务的原始会话
     * @param repositories 当前框架的仓储构造器
     */
    protected MybatisMQInboxStore(SqlSession session,
                                  Function<MybatisTransactions<InboxRecordMapper>, InboxRecordOperations> repositories) {
        this.repository = repositories.apply(
                new MybatisTransactions<>(session, InboxRecordMapper.class));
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
        return repository.insertIfAbsent(consumerId, messageId, processedAt, ThreadContext.get(ContextConstants.TENANT_ID));
    }
}
