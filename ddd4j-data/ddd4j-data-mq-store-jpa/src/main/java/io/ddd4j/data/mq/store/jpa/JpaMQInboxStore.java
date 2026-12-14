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
package io.ddd4j.data.mq.store.jpa;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.mq.store.jpa.entity.InboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.repository.JpaInboxRecordRepository;
import io.ddd4j.data.mq.store.jpa.repository.impl.JpaInboxRecordRepositoryImpl;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQInboxStore;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.Objects;

/**
 * 使用调用方同一 EntityManager 与事务实现 Inbox 去重。
 *
 * <p>普通重复按业务唯一键查询；并发首次写入由数据库唯一约束最终裁决。
 * 唯一键异常会向外传播，使消费重试，而不是把并发冲突吞掉后继续业务。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class JpaMQInboxStore implements MQInboxStore {

    /**
     * 宿主提供并负责关闭的实体管理器。
     */
    protected final EntityManager entityManager;

    /**
     * 仅操作当前持久化上下文中的消息记录。
     */
    private final JpaInboxRecordRepository repository;

    /**
     * 使用当前消费事务的实体管理器，调用方负责其生命周期和事务提交。
     *
     * @param entityManager 消费事务绑定的实体管理器
     */
    public JpaMQInboxStore(EntityManager entityManager) {
        this(entityManager, new JpaInboxRecordRepositoryImpl(entityManager));
    }

    /**
     * 由容器适配器提供绑定同一事务上下文的仓储。
     *
     * @param entityManager 业务持久化上下文
     * @param repository    当前框架的消费去重仓储
     */
    protected JpaMQInboxStore(EntityManager entityManager, JpaInboxRecordRepository repository) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * 校验消息记录能随当前业务事务一同提交或回滚。
     *
     * @param message 事务缺失时的提示，Panache 子类仅允许已加入的 JTA 事务
     */
    protected void requireBusinessTransaction(String message) {
        JpaAggregateRepository.requireTransaction(entityManager, message);
    }

    /**
     * 在消费事务内记录首次消息；重复消息返回 false，不执行业务处理器。
     *
     * @param consumerId  独立去重的消费者标识
     * @param messageId   全局消息标识
     * @param processedAt 消费端登记处理完成的时间
     * @return 首次登记成功时为 {@code true}，重复消息返回 {@code false}
     */
    @Override
    public boolean recordIfAbsent(String consumerId, String messageId, Instant processedAt) {
        if (StrKit.isBlank(consumerId)) {
            throw new IllegalArgumentException("consumerId must not be blank");
        }
        if (StrKit.isBlank(messageId)) {
            throw new IllegalArgumentException("messageId must not be blank");
        }
        Objects.requireNonNull(processedAt, "processedAt must not be null");
        requireBusinessTransaction("recordIfAbsent requires an active consumer transaction");
        InboxRecordEntity record = new InboxRecordEntity(consumerId, messageId, processedAt);
        record.setTenantId(ThreadContext.get(ContextConstants.TENANT_ID));
        return repository.insertIfAbsent(record);
    }
}
