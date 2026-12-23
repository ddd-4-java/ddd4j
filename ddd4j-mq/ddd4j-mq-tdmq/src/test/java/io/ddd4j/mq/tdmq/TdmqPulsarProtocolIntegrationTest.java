/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package io.ddd4j.mq.tdmq;

import io.ddd4j.kit.lang.MapKit;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.event.MQEventSerialization;
import io.ddd4j.mq.listener.MQListener;
import io.ddd4j.mq.message.Acknowledgment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PulsarContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 TDMQ 配置通过真实 Pulsar 协议跨客户端投递，并保留业务因果头。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class TdmqPulsarProtocolIntegrationTest {

    /**
     * 为当前集成测试提供独立 Pulsar 服务的容器。
     */
    @Container
    static final PulsarContainer PULSAR = new PulsarContainer(DockerImageName.parse("apachepulsar/pulsar:4.2.4"))
            .withTmpFs(MapKit.builder("/pulsar/data", "rw,mode=1777")
                    .put("/pulsar/logs", "rw,mode=1777").build());

    /**
     * 测试结束后执行 <code>BaseContext.clear()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void clearContext() {
        BaseContext.clear();
    }

    /**
     * 验证<code>delivered.await(30, TimeUnit.SECONDS)</code>为真，<code>received.get().getMsgId()</code> 等于 <code>event.getMsgId()</code>，<code>received.get().getCausationId()</code> 等于 <code>event.getCausationId()</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void configuredBrokerDeliversBetweenIndependentClientsWithCausality() throws Exception {
        String topic = "tdmq-" + UUID.randomUUID();
        TdmqProperties properties = new TdmqProperties();
        properties.setServiceUrl(PULSAR.getPulsarBrokerUrl());
        properties.setTenant("public");
        properties.setNamespace("default");
        properties.setDefaultGroup("tdmq-it-" + UUID.randomUUID());
        properties.setEnabled(true);
        properties.setBroker("tdmq");

        CountDownLatch delivered = new CountDownLatch(1);
        AtomicReference<MQEvent> received = new AtomicReference<>();
        MQListener listener = MQListener.builder().group(properties.getDefaultGroup())
                .topic(topic).tags("*").build();
        MQEventSerialization serialization = new MQEventSerialization() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T serialize(Object event) {
                return (T) "{}";
            }

            @Override
            public <S, T> T deserialize(S value, Class<T> type) {
                return type.cast(new MQEvent());
            }
        };

        TdmqMQClient consumer = new TdmqMQClient(properties) {
            @Override
            public void consume(MQListener activeListener, MQEvent event, Acknowledgment ack) {
                received.set(event);
                delivered.countDown();
            }
        };
        TdmqMQClient producer = new TdmqMQClient(properties);
        try {
            consumer.init(Collections.singletonList(listener), properties, serialization, null);
            producer.init(Collections.emptyList(), properties, serialization, null);
            MQEvent event = new MQEvent();
            event.setTopic(topic);
            event.setMsgId("message-" + UUID.randomUUID());
            event.setCorrelationId("correlation-" + UUID.randomUUID());
            event.setCausationId("causation-" + UUID.randomUUID());
            event.publish();

            assertTrue(delivered.await(30, TimeUnit.SECONDS),
                    "TDMQ clients with a service URL must exchange messages through the broker");
            assertEquals(event.getMsgId(), received.get().getMsgId());
            assertEquals(event.getCorrelationId(), received.get().getCorrelationId());
            assertEquals(event.getCausationId(), received.get().getCausationId());
        } finally {
            producer.close();
            consumer.close();
        }
    }

    /**
     * 验证<code>retried.await(30, TimeUnit.SECONDS)</code>为真，<code>attempts.get()</code> 等于 <code>2</code>，<code>redeliveredId.get()</code> 等于 <code>event.getMsgId()</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void failedConsumerIsRedeliveredWithStableBusinessId() throws Exception {
        verifyRedelivery(false, 2);
    }

    /** 验证显式负确认后正常返回不会触发第二次自动确认。 */
    @Test
    void explicitNegativeAckSurvivesNormalListenerReturn() throws Exception {
        verifyRedelivery(true, 2);
    }

    @Test
    void exceptionThenNegativeAckKeepsIdentity() throws Exception {
        verifyRedelivery(false, 3);
    }

    private void verifyRedelivery(boolean explicit, int expected) throws Exception {
        String topic = "tdmq-retry-" + UUID.randomUUID();
        TdmqProperties properties = new TdmqProperties();
        properties.setServiceUrl(PULSAR.getPulsarBrokerUrl());
        properties.setTenant("public");
        properties.setNamespace("default");
        properties.setDefaultGroup("tdmq-retry-" + UUID.randomUUID());
        properties.setEnabled(true);
        properties.setBroker("tdmq");

        CountDownLatch retried = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        AtomicReference<String> originalId = new AtomicReference<>();
        AtomicReference<String> redeliveredId = new AtomicReference<>();
        MQListener listener = MQListener.builder().group(properties.getDefaultGroup())
                .topic(topic).tags("*").build();
        MQEventSerialization serialization = new MQEventSerialization() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T serialize(Object event) {
                return (T) "{}";
            }

            @Override
            public <S, T> T deserialize(S value, Class<T> type) {
                return type.cast(new MQEvent());
            }
        };

        TdmqMQClient consumer = new TdmqMQClient(properties) {
            @Override
            public void consume(MQListener activeListener, MQEvent event, Acknowledgment ack) {
                int attempt = attempts.incrementAndGet();
                if (attempt == 1) {
                    originalId.set(event.getMsgId());
                    if (explicit) {
                        ack.nack(true);
                        return;
                    }
                    throw new IllegalStateException("first delivery fails");
                }
                if (attempt < expected) {
                    assertEquals(originalId.get(), event.getMsgId());
                    ack.nack(true);
                    return;
                }
                ack.ack();
                redeliveredId.set(event.getMsgId());
                retried.countDown();
            }
        };
        TdmqMQClient producer = new TdmqMQClient(properties);
        try {
            consumer.init(Collections.singletonList(listener), properties, serialization, null);
            producer.init(Collections.emptyList(), properties, serialization, null);
            MQEvent event = new MQEvent();
            event.setTopic(topic);
            event.setMsgId("retry-" + UUID.randomUUID());
            event.publish();

            assertTrue(retried.await(30, TimeUnit.SECONDS),
                    "failed TDMQ delivery must be redelivered by the broker");
            assertEquals(expected, attempts.get());
            assertEquals(event.getMsgId(), originalId.get());
            assertEquals(event.getMsgId(), redeliveredId.get());
        } finally {
            producer.close();
            consumer.close();
        }
    }

}
