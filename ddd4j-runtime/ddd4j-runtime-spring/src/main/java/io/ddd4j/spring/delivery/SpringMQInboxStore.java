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
package io.ddd4j.spring.delivery;

import io.ddd4j.data.mq.store.jpa.JpaMQInboxStore;
import io.ddd4j.mq.delivery.MQInboxStore;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Objects;

/**
 * 将 Inbox 去重加入调用方现有 Spring 消费事务，不创建或提交独立事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SpringMQInboxStore implements MQInboxStore {

    /**
     * 为消息或投影事务提供实体管理器的工厂。
     */
    private final EntityManagerFactory entityManagerFactory;

    /**
     * 使用消费事务对应的 JPA 工厂创建存储。
     *
     * @param entityManagerFactory 消费业务使用的实体管理器工厂
     */
    public SpringMQInboxStore(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = Objects.requireNonNull(entityManagerFactory, "entityManagerFactory must not be null");
    }

    /**
     * 在当前消费事务中记录消息；无活动事务时拒绝执行，避免标记先于业务提交。
     *
     * @param consumerId  独立去重的消费者标识
     * @param messageId   全局消息标识
     * @param processedAt 消费端登记处理完成的时间
     * @return 首次登记成功时为 {@code true}，重复消息返回 {@code false}
     */
    @Override
    public boolean recordIfAbsent(String consumerId, String messageId, Instant processedAt) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Inbox recordIfAbsent requires an active consumer transaction");
        }
        return new JpaMQInboxStore(SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory))
                .recordIfAbsent(consumerId, messageId, processedAt);
    }
}
