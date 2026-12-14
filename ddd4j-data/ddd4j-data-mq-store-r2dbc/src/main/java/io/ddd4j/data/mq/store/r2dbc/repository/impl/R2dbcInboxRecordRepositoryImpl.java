package io.ddd4j.data.mq.store.r2dbc.repository.impl;

import io.ddd4j.data.mq.store.r2dbc.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.r2dbc.model.InboxRecord;
import io.ddd4j.data.mq.store.r2dbc.query.InboxRecordQuery;
import io.ddd4j.data.mq.store.r2dbc.repository.R2dbcInboxRecordRepository;
import io.ddd4j.data.r2dbc.repository.R2dbcStatements;
import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * 同一连接检查和写入消费标记。并发插入冲突由唯一键裁决，异常交给业务事务回滚。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcInboxRecordRepositoryImpl
        extends BaseRepositoryImpl<InboxRecord, InboxRecordEntity, InboxRecordQuery, Long>
        implements R2dbcInboxRecordRepository {

    /**
     * 仅绑定专用存储协议，连接由调用方按操作传入。
     */
    public R2dbcInboxRecordRepositoryImpl() {
        super(Scope.STORAGE);
    }

    @Override
    public Mono<Boolean> insertIfAbsent(Connection connection, String consumerId, String messageId,
                                        Instant processedAt, String tenantId) {
        return Mono.from(connection.createStatement("select msg_id from ddd4j_mq_inbox "
                                + "where consumer_id=$1 and msg_id=$2")
                        .bind(0, consumerId).bind(1, messageId).execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, String.class))))
                .hasElement()
                .flatMap(duplicate -> {
                    if (duplicate) {
                        return Mono.just(false);
                    }
                    InboxRecordEntity row = new InboxRecordEntity();
                    row.setConsumerId(consumerId);
                    row.setMessageId(messageId);
                    row.setProcessedAt(processedAt);
                    row.setTenantId(tenantId);
                    return super.insertData(connection, "insert into ddd4j_mq_inbox "
                            + "(consumer_id, msg_id, processed_time, tenant_id) values ($1,$2,$3,$4)", statement -> {
                        statement.bind(0, row.getConsumerId()).bind(1, row.getMessageId())
                                .bind(2, row.getProcessedAt().atOffset(ZoneOffset.UTC));
                        R2dbcStatements.bindNullable(statement, 3, row.getTenantId(), String.class);
                        return statement;
                    }).map(updated -> updated == 1L);
                });
    }
}
