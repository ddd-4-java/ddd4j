package io.ddd4j.data.mq.store.panache.query;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.data.mq.store.panache.model.OutboxRecord;

import java.util.Objects;

/**
 * 按全局消息标识定位待发消息，不追加租户条件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class OutboxRecordQuery extends Query<OutboxRecord> {

    /**
     * 构造待发消息的唯一性查询。
     *
     * @param messageId 全局消息标识
     * @return 匹配该记录的查询
     */
    public static OutboxRecordQuery message(String messageId) {
        OutboxRecordQuery query = new OutboxRecordQuery();
        query.eq(OutboxRecord::getMessageId, Objects.requireNonNull(messageId, "messageId"));
        return query;
    }
}
