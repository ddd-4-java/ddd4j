package io.ddd4j.data.mq.store.r2dbc.repository;

import io.ddd4j.data.mq.store.r2dbc.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.r2dbc.model.InboxRecord;
import io.ddd4j.data.mq.store.r2dbc.query.InboxRecordQuery;
import io.ddd4j.data.r2dbc.repository.R2dbcAggregateRepository;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;

import java.time.Instant;

/**
 * 使用调用方的消费事务登记 Inbox。租户只用于检索，去重键由消费者和消息标识组成。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface R2dbcInboxRecordRepository
        extends R2dbcAggregateRepository<InboxRecord, InboxRecordEntity, InboxRecordQuery, Long> {

    /**
     * 仅当消费者尚未处理此消息时写入登记记录。
     *
     * @param connection  消费者事务连接
     * @param consumerId  消费者标识
     * @param messageId   全局消息标识
     * @param processedAt 消费时间
     * @param tenantId    可选的租户标识
     * @return 首次登记时发出真值
     */
    Mono<Boolean> insertIfAbsent(Connection connection, String consumerId, String messageId,
                                 Instant processedAt, String tenantId);
}
