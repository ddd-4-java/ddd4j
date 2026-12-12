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

import io.ddd4j.mq.delivery.MQDeliveryObserver;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxDispatchResult;
import io.ddd4j.mq.delivery.MQOutboxDispatcher;
import io.ddd4j.mq.delivery.MQOutboxSender;
import io.ddd4j.mq.delivery.NoopMQDeliveryObserver;
import io.ddd4j.data.mq.store.jpa.JpaMQOutboxStore;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import java.time.Instant;
import java.util.Objects;

/**
 * 每轮创建并关闭独立 JPA 资源的 Outbox 派发器，Broker 调用位于存储事务之外。
 */
public final class SpringOutboxDispatcher {

    private final EntityManagerFactory entityManagerFactory;
    private final MQOutboxSender sender;
    private final MQDeliveryPolicy policy;
    private final MQDeliveryObserver observer;

    /**
     * 使用默认观察器创建派发器。
     *
     * @param entityManagerFactory 独立 JPA 资源工厂
     * @param sender               等待 Broker ACK 的原生发送端口
     * @param policy               租约与退避策略
     */
    public SpringOutboxDispatcher(EntityManagerFactory entityManagerFactory, MQOutboxSender sender,
                                  MQDeliveryPolicy policy) {
        this(entityManagerFactory, sender, policy, NoopMQDeliveryObserver.INSTANCE);
    }

    /**
     * 创建带旁路观察器的派发器。
     *
     * @param entityManagerFactory 独立 JPA 资源工厂
     * @param sender               Broker 原生发送端口
     * @param policy               租约与退避策略
     * @param observer             投递结果观察器
     */
    public SpringOutboxDispatcher(EntityManagerFactory entityManagerFactory, MQOutboxSender sender,
                                  MQDeliveryPolicy policy, MQDeliveryObserver observer) {
        this.entityManagerFactory = Objects.requireNonNull(entityManagerFactory, "entityManagerFactory must not be null");
        this.sender = Objects.requireNonNull(sender, "sender must not be null");
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
        this.observer = Objects.requireNonNull(observer, "observer must not be null");
    }

    /**
     * 每轮使用新的 EntityManager 执行 claim/send/confirm，结束后总是关闭资源。
     *
     * @param leaseOwner 当前发布实例标识
     * @param limit      最多领取数量
     * @param now        当前时间
     * @return 本轮派发结果
     */
    public MQOutboxDispatchResult dispatch(String leaseOwner, int limit, Instant now) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            MQOutboxDispatcher dispatcher = new MQOutboxDispatcher(
                    new JpaMQOutboxStore(entityManager), sender, policy, observer);
            return dispatcher.dispatch(leaseOwner, limit, now);
        } finally {
            entityManager.close();
        }
    }
}
