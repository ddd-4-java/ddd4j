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

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import io.ddd4j.mq.delivery.MQDeliveryObserver;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQInboxStore;
import io.ddd4j.mq.delivery.MQOutboxSender;
import io.ddd4j.mq.delivery.NoopMQDeliveryObserver;
import io.ddd4j.mq.integration.ReliableEventWriter;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DeferredImportSelector;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 显式 Spring 可靠投递装配入口，业务需提供 JPA、事务和 Broker 原生发送端口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SpringMQDeliveryConfig implements DeferredImportSelector {

    /**
     * 返回消息可靠投递需要导入的配置类名。
     *
     * @param metadata 触发当前装配步骤的注解元数据
     * @return Spring 装配投递组件所需的配置类
     */
    @Override
    public String[] selectImports(AnnotationMetadata metadata) {
        return new String[]{DeliveryConfiguration.class.getName()};
    }

    /**
     * 只负责容器接线，不创建内存 Outbox 或伪造 Broker。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Configuration(proxyBeanMethods = false)
    public static class DeliveryConfiguration {

        /**
         * 创建参与 Spring 业务事务的集成事件写入器。
         *
         * @param entityManagerFactory 业务 JPA 工厂
         * @param transactionManager   业务 Spring 事务管理器
         * @param objectMapper         可选公开协议序列化器
         * @return 事务内 Outbox 写入器
         */
        @Bean
        public ReliableEventWriter springIntegrationEventWriter(EntityManagerFactory entityManagerFactory,
                                                                PlatformTransactionManager transactionManager,
                                                                ObjectProvider<ObjectMapper> objectMapper) {
            ObjectMapper mapper = objectMapper.getIfAvailable(
                    () -> JsonMapper.builder().findAndAddModules()
                            // 无应用序列化器时沿用集成事件的十进制秒格式。
                            .enable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS,
                                    DateTimeFeature.WRITE_DATE_TIMESTAMPS_AS_NANOSECONDS)
                            .build());
            return new SpringIntegrationEventWriter(entityManagerFactory, transactionManager, mapper);
        }

        /**
         * 创建参与现有消费事务的 Inbox 存储。
         *
         * @param entityManagerFactory 消费业务对应的 JPA 工厂
         * @return 不独立提交去重标记的 Inbox 存储
         */
        @Bean
        public MQInboxStore springMQInboxStore(EntityManagerFactory entityManagerFactory) {
            return new SpringMQInboxStore(entityManagerFactory);
        }

        /**
         * 创建独立短事务的 Outbox 派发器，复用现有默认策略或业务覆盖策略。
         *
         * @param entityManagerFactory 独立 JPA 资源工厂
         * @param sender               等待 Broker ACK 的原生发送端口
         * @param policy               可选租约与重试策略
         * @param observer             可选投递观察器
         * @return 每轮关闭 JPA 资源的派发器
         */
        @Bean
        public SpringOutboxDispatcher springOutboxDispatcher(EntityManagerFactory entityManagerFactory,
                                                             MQOutboxSender sender,
                                                             ObjectProvider<MQDeliveryPolicy> policy,
                                                             ObjectProvider<MQDeliveryObserver> observer) {
            return new SpringOutboxDispatcher(entityManagerFactory, sender,
                    policy.getIfAvailable(MQDeliveryPolicy::productionDefault),
                    observer.getIfAvailable(() -> NoopMQDeliveryObserver.INSTANCE));
        }
    }
}
