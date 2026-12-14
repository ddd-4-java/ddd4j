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
package io.ddd4j.mq.delivery;

import io.ddd4j.kit.lang.StrKit;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 将 Inbox 去重和消费者业务处理串联的协调器。
 *
 * <p>调用此类的方法与业务处理器必须由同一个事务拦截器包裹：首次记录和业务写入一起提交，
 * 处理器抛异常时一起回滚，重复消息则不再执行业务处理但仍应由调用方 ACK。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public final class MQInboxProcessor {

    /**
     * 检查并记录消息消费处理状态的收件箱存储。
     */
    private final MQInboxStore store;
    /**
     * 此收件箱处理器所属的逻辑消费者标识。
     */
    private final String consumerId;
    /**
     * 接收消息投递或运行状态变化的回调。
     */
    private final MQDeliveryObserver observer;

    /**
     * 创建使用默认观察器的 Inbox 处理器。
     *
     * @param store      Inbox 持久化端口
     * @param consumerId 稳定消费者标识
     */
    public MQInboxProcessor(MQInboxStore store, String consumerId) {
        this(store, consumerId, NoopMQDeliveryObserver.INSTANCE);
    }

    /**
     * 创建带投递结果观察器的 Inbox 处理器。
     *
     * @param store      Inbox 持久化端口
     * @param consumerId 稳定消费者标识
     * @param observer   旁路观测实现
     */
    public MQInboxProcessor(MQInboxStore store, String consumerId, MQDeliveryObserver observer) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        if (StrKit.isBlank(consumerId)) {
            throw new IllegalArgumentException("consumerId must not be blank");
        }
        this.consumerId = consumerId;
        this.observer = Objects.requireNonNull(observer, "observer must not be null");
    }

    /**
     * 处理一条可靠消息。
     *
     * @param messageId   生产端稳定消息标识
     * @param processedAt 当前处理时间
     * @param handler     业务处理器
     * @return {@code true} 表示首次处理，{@code false} 表示重复消息
     */
    public boolean process(String messageId, Instant processedAt, Runnable handler) {
        if (StrKit.isBlank(messageId)) {
            throw new IllegalArgumentException("messageId must not be blank");
        }
        Objects.requireNonNull(processedAt, "processedAt must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        try {
            if (!store.recordIfAbsent(consumerId, messageId, processedAt)) {
                notifyObserver(deliveryObserver -> deliveryObserver.onInboxDuplicate(consumerId, messageId));
                return false;
            }
            handler.run();
            notifyObserver(deliveryObserver -> deliveryObserver.onInboxProcessed(consumerId, messageId));
            return true;
        } catch (RuntimeException exception) {
            notifyObserver(deliveryObserver -> deliveryObserver.onInboxFailed(consumerId, messageId));
            throw exception;
        }
    }

    /**
     * 通知投递观察器并记录其运行时异常，避免影响实际投递路径。
     *
     * @param action 要在当前观察器上调用的通知动作
     */
    private void notifyObserver(Consumer<MQDeliveryObserver> action) {
        try {
            action.accept(observer);
        } catch (RuntimeException exception) {
            log.warn("MQ delivery observer failed and was ignored", exception);
        }
    }
}
