/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.data.mq.store.r2dbc;

import io.ddd4j.kit.lang.StrKit;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * 使用调用方同一 R2DBC 事务连接实现 Inbox 去重，复合唯一键由数据库最终裁决。
 */
public final class R2dbcMQInboxStore {

    /**
     * 在消费事务内记录首次消息，重复消息返回 false。
     *
     * @param connection  已开启消费事务的连接，业务写入也使用该连接
     * @param consumerId  稳定消费者标识
     * @param messageId   生产端稳定消息标识
     * @param processedAt 首次处理时间
     * @return 首次处理为 true，已处理为 false；并发唯一键冲突以错误信号传播以触发重试
     */
    public Mono<Boolean> recordIfAbsent(Connection connection, String consumerId, String messageId,
                                        Instant processedAt) {
        Objects.requireNonNull(connection, "connection must not be null");
        if (StrKit.isBlank(consumerId)) {
            throw new IllegalArgumentException("consumerId must not be blank");
        }
        if (StrKit.isBlank(messageId)) {
            throw new IllegalArgumentException("messageId must not be blank");
        }
        Objects.requireNonNull(processedAt, "processedAt must not be null");
        return Mono.defer(() -> {
            if (connection.isAutoCommit()) {
                throw new IllegalStateException("recordIfAbsent requires an active consumer transaction");
            }
            return Mono.from(connection.createStatement("select message_id from ddd4j_mq_inbox "
                            + "where consumer_id=$1 and message_id=$2")
                .bind(0, consumerId)
                .bind(1, messageId)
                .execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, String.class))))
                .map(found -> false)
                .defaultIfEmpty(true)
                .flatMap(first -> {
                    if (!first) {
                        return Mono.just(false);
                    }
                    return Mono.from(connection.createStatement("insert into ddd4j_mq_inbox "
                                    + "(consumer_id, message_id, processed_at) values ($1,$2,$3)")
                            .bind(0, consumerId)
                            .bind(1, messageId)
                            .bind(2, processedAt.atOffset(ZoneOffset.UTC))
                            .execute())
                            .flatMap(result -> Mono.from(result.getRowsUpdated()))
                            .map(updated -> updated == 1L);
                });
        });
    }
}
