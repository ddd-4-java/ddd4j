/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0.
 */
package io.ddd4j.mq.kafka;

import io.ddd4j.core.context.BaseContext;
import io.ddd4j.mq.MQProperties;
import io.ddd4j.mq.annotation.MQEventListener;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.listener.MQListener;
import io.ddd4j.mq.serialization.JsonMQEventSerialization;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 由独立管理客户端读取 Kafka 消费组位点，验证失败记录不能被后续记录越过。 */
@Testcontainers(disabledWithoutDocker = true)
class KafkaRetryOffsetTest {
    @Container
    static final KafkaContainer BROKER = new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.1"));

    @Test
    void retryBlocksLaterRecordUntilBrokerCommit() throws Exception {
        KafkaMQProperties kafka = new KafkaMQProperties();
        kafka.setBootstrapServers(BROKER.getBootstrapServers());
        kafka.setDefaultTopicPartitions(1);
        kafka.setAutoCreateTopics(true);
        kafka.setGroupIdPrefix("retry");
        MQProperties properties = new MQProperties();
        properties.setEnabled(true);
        properties.setBroker("kafka");
        properties.setNamespace("it");
        properties.setDefaultTopic("RECOVERY");
        Handler handler = new Handler();
        Method method = Handler.class.getMethod("accept", MQEvent.class);
        MQListener listener = MQListener.of(handler, method, method.getAnnotation(MQEventListener.class));
        KafkaMQClient client = new KafkaMQClient(kafka, null);
        try (AdminClient admin = AdminClient.create(kafka.adminProperties())) {
            client.init(Collections.singletonList(listener), properties, new JsonMQEventSerialization(), null);
            publish("first");
            publish("second");
            assertTrue(handler.retry.await(35, TimeUnit.SECONDS), "missing retry");
            assertEquals(Collections.nCopies(2, "first"), handler.messages);
            assertTrue(offsets(admin).isEmpty(), "offset advanced during the failed delivery");
            handler.allowCommit.countDown();
            assertTrue(handler.second.await(15, TimeUnit.SECONDS), "later record was lost");
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            Map<TopicPartition, OffsetAndMetadata> committed = offsets(admin);
            while (committed.values().stream().noneMatch(offset -> offset.offset() == 2)
                    && System.nanoTime() < end) {
                TimeUnit.MILLISECONDS.sleep(100);
                committed = offsets(admin);
            }
            assertEquals(1, committed.size());
            assertEquals(2L, committed.values().iterator().next().offset());
            assertEquals(3, handler.messages.size());
            assertEquals("second", handler.messages.get(2));
        } finally {
            handler.allowCommit.countDown();
            try {
                client.close();
            } finally {
                BaseContext.clear();
            }
        }
    }

    private static Map<TopicPartition, OffsetAndMetadata> offsets(AdminClient admin) throws Exception {
        return admin.listConsumerGroupOffsets("retry-accept").partitionsToOffsetAndMetadata()
                .get(10, TimeUnit.SECONDS);
    }

    private static void publish(String id) {
        MQEvent event = new MQEvent();
        event.setTopic("RECOVERY");
        event.setTag("paid");
        event.setMsgId(id);
        event.publish();
    }

    /** 在第二次处理第一条消息时暂停，向测试线程暴露提交前的窗口。 */
    public static final class Handler {
        private final CountDownLatch retry = new CountDownLatch(1);
        private final CountDownLatch allowCommit = new CountDownLatch(1);
        private final CountDownLatch second = new CountDownLatch(1);
        private final List<String> messages = new CopyOnWriteArrayList<>();

        /** 首次投递模拟业务失败，重投完成后才接受后续消息。 */
        @MQEventListener(topic = "RECOVERY", tags = "paid")
        public void accept(MQEvent event) throws InterruptedException {
            messages.add(event.getMsgId());
            if (messages.size() == 1) {
                throw new IllegalStateException("injected failure before offset commit");
            }
            if ("first".equals(event.getMsgId())) {
                retry.countDown();
                if (!allowCommit.await(25, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("retry was not released");
                }
            } else {
                second.countDown();
            }
        }
    }
}
