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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.data.mq.store.jpa.JpaMQOutboxStore;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.OutboxIntegrationEventWriter;
import io.ddd4j.mq.integration.PublishResult;
import io.ddd4j.mq.integration.ReliableEventWriter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Objects;

/**
 * 使用 Spring 事务上下文写入 Outbox，确保业务与消息记录原子提交或回滚。
 */
public final class SpringIntegrationEventWriter implements ReliableEventWriter {

    private final EntityManagerFactory entityManagerFactory;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    /**
     * 使用 Spring 事务管理器与公开 JSON 序列化器创建写入器。
     *
     * @param entityManagerFactory JPA 实体管理器工厂
     * @param transactionManager   Spring 事务管理器
     * @param objectMapper         集成事件序列化器
     */
    public SpringIntegrationEventWriter(EntityManagerFactory entityManagerFactory,
                                        PlatformTransactionManager transactionManager, ObjectMapper objectMapper) {
        this.entityManagerFactory = Objects.requireNonNull(entityManagerFactory, "entityManagerFactory must not be null");
        this.transactionTemplate = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * 在 REQUIRED 事务中写入待投递事件；加入现有业务事务时由最外层决定提交或回滚。
     */
    @Override
    public PublishResult append(IntegrationEventEnvelope event, String destination, Instant availableAt) {
        return transactionTemplate.execute(status -> {
            EntityManager entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
            OutboxIntegrationEventWriter writer = new OutboxIntegrationEventWriter(
                    new JpaMQOutboxStore(entityManager), objectMapper);
            return writer.append(event, destination, availableAt);
        });
    }
}
