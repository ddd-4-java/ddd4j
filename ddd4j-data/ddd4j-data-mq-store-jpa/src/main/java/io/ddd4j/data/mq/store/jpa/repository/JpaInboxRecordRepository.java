package io.ddd4j.data.mq.store.jpa.repository;

import io.ddd4j.data.mq.store.jpa.entity.InboxRecordEntity;

/**
 * 在消费事务内以消费者和全局消息标识去重。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface JpaInboxRecordRepository {

    /**
     * 登记同一消费者首次处理的消息，已登记记录不重复写入。
     *
     * @param record 消费记录，租户仅用于检索
     * @return 本次新建记录时为真
     */
    boolean insertIfAbsent(InboxRecordEntity record);
}
