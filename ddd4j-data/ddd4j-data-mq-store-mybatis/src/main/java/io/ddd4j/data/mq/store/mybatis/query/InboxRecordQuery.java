package io.ddd4j.data.mq.store.mybatis.query;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.data.mq.store.mybatis.model.InboxRecord;

import java.util.Objects;

/**
 * 按消费方和全局消息标识定位消费登记，不追加租户条件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class InboxRecordQuery extends Query<InboxRecord> {

    /**
     * 构造消费登记的唯一性查询。
     *
     * @param consumerId 消费方标识
     * @param messageId  全局消息标识
     * @return 匹配该记录的查询
     */
    public static InboxRecordQuery consumption(String consumerId, String messageId) {
        InboxRecordQuery query = new InboxRecordQuery();
        query.eq(InboxRecord::getConsumerId, Objects.requireNonNull(consumerId, "consumerId"));
        query.eq(InboxRecord::getMessageId, Objects.requireNonNull(messageId, "messageId"));
        return query;
    }
}
