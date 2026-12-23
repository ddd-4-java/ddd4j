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
package io.ddd4j.mq.sqs;

import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.listener.MQListener;
import io.ddd4j.mq.serialization.JsonMQEventSerialization;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用真实 SQS 兼容协议端点验证适配器发布、消费与确认路径。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class SqsBrokerIntegrationTest {

    /**
     * 为集成测试提供隔离 <code>Generic</code> 服务的容器。
     */
    @Container
    static final GenericContainer<?> SQS = new GenericContainer<>(
            DockerImageName.parse("softwaremill/elasticmq:1.6.16"))
            .withExposedPorts(9324)
            .waitingFor(Wait.forListeningPort())
            .withStartupTimeout(Duration.ofMinutes(2));

    /**
     * 调用 <code>System.nanoTime()</code>、<code>TimeUnit.SECONDS.toNanos()</code>、<code>nativeClient.getQueueAttributes()</code> 执行当前夹具操作。
     *
     * @param nativeClient 传给 <code>nativeClient.getQueueAttributes()</code> 的 <code>SqsClient</code> 输入
     * @param queueUrl     传给 <code>nativeClient.getQueueAttributes()</code> 的 <code>String</code> 输入
     * @throws Exception 等待并发操作时失败
     */
    private static void awaitQueueEmpty(SqsClient nativeClient, String queueUrl) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        int outstanding;
        do {
            Map<QueueAttributeName, String> counts = nativeClient.getQueueAttributes(r ->
                            r.queueUrl(queueUrl).attributeNames(
                                    QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES,
                                    QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE))
                    .attributes();
            outstanding = Integer.parseInt(counts.get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES))
                    + Integer.parseInt(counts.get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE));
            if (outstanding == 0) {
                break;
            }
            Thread.sleep(50L);
        } while (System.nanoTime() < deadline);
        assertEquals(0, outstanding);
    }

    /**
     * 验证<code>adapter.initConsumer(listener, properties)</code>为真，<code>receiver.received.await(10, TimeUnit.SECONDS)</code>为真，<code>receiver.correlationId</code> 等于 <code>event.getCorrelationId()</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void publishesConsumesAndDeletesMessageThroughSqsProtocol() throws Exception {
        SqsProperties properties = new SqsProperties();
        properties.setEndpointOverride("http://" + SQS.getHost() + ":" + SQS.getMappedPort(9324));
        properties.setAccessKey("test");
        properties.setSecretKey("test");
        properties.setWaitTimeSeconds(0);
        properties.setPollIntervalMs(50L);

        try (SqsClient nativeClient = properties.client()) {
            String queueUrl = nativeClient.createQueue(r -> r.queueName("ddd4j-it-" + System.nanoTime()))
                    .queueUrl();
            RecordingListener receiver = new RecordingListener();
            MQListener listener = new MQListener(receiver,
                    RecordingListener.class.getMethod("handle", MQEvent.class),
                    "ddd4j-sqs-it", "ddd4j", queueUrl, "*",
                    Collections.singletonList("*"), ".");
            SqsMQClient adapter = new SqsMQClient(properties) {
                @Override
                public io.ddd4j.mq.event.MQEventSerialization serialization() {
                    return new JsonMQEventSerialization();
                }
            };
            try {
                assertTrue(adapter.initConsumer(listener, properties));
                MQEvent event = new MQEvent();
                event.setMsgId("sqs-protocol-message");
                event.setNamespace("ddd4j");
                event.setTopic(queueUrl);
                event.setCorrelationId("sqs-correlation");
                adapter.initProducer(properties).accept(event);

                assertTrue(receiver.received.await(10, TimeUnit.SECONDS));
                assertEquals(event.getMsgId(), receiver.messageId);
                assertEquals(event.getCorrelationId(), receiver.correlationId);
                awaitQueueEmpty(nativeClient, queueUrl);
            } finally {
                adapter.close();
            }
        }
    }

    /**
     * 验证<code>adapter.initConsumer(listener, properties)</code>为真，<code>receiver.receivedTwice.await(10, TimeUnit.SECONDS)</code>为真，<code>receiver.correlationId</code> 等于 <code>event.getCorrelationId()</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void redeliversAfterListenerFailureAndDeletesAfterSuccess() throws Exception {
        SqsProperties properties = new SqsProperties();
        properties.setEndpointOverride("http://" + SQS.getHost() + ":" + SQS.getMappedPort(9324));
        properties.setAccessKey("test");
        properties.setSecretKey("test");
        properties.setWaitTimeSeconds(0);
        properties.setPollIntervalMs(50L);

        try (SqsClient nativeClient = properties.client()) {
            String queueUrl = nativeClient.createQueue(r -> r.queueName("ddd4j-retry-" + System.nanoTime()))
                    .queueUrl();
            FailOnceListener receiver = new FailOnceListener();
            MQListener listener = new MQListener(receiver,
                    FailOnceListener.class.getMethod("handle", MQEvent.class),
                    "ddd4j-sqs-retry", "ddd4j", queueUrl, "*",
                    Collections.singletonList("*"), ".");
            SqsMQClient adapter = new SqsMQClient(properties) {
                @Override
                public io.ddd4j.mq.event.MQEventSerialization serialization() {
                    return new JsonMQEventSerialization();
                }
            };
            try {
                assertTrue(adapter.initConsumer(listener, properties));
                MQEvent event = new MQEvent();
                event.setMsgId("sqs-retry-message");
                event.setNamespace("ddd4j");
                event.setTopic(queueUrl);
                event.setCorrelationId("sqs-retry-correlation");
                adapter.initProducer(properties).accept(event);

                assertTrue(receiver.receivedTwice.await(10, TimeUnit.SECONDS));
                assertEquals(2, receiver.attempts.get());
                assertEquals(event.getMsgId(), receiver.messageId);
                assertEquals(event.getCorrelationId(), receiver.correlationId);
                awaitQueueEmpty(nativeClient, queueUrl);
            } finally {
                adapter.close();
            }
        }
    }

    /**
     * 记录实际消费到的消息值。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class RecordingListener {
        /**
         * 等待数据到达的同步门闩。
         */
        private final CountDownLatch received = new CountDownLatch(1);
        /**
         * 消息标识。
         */
        private volatile String messageId;
        /**
         * 用于关联同一次操作产生的事件或消息的标识。
         */
        private volatile String correlationId;

        /**
         * 记录监听器收到的消息。
         *
         * @param event 实际消费的消息
         */
        public void handle(MQEvent event) {
            messageId = event.getMsgId();
            correlationId = event.getCorrelationId();
            received.countDown();
        }
    }

    /**
     * 第一次消费失败，第二次记录实际重投。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class FailOnceListener {
        /**
         * 跟踪测试操作的调用或重试次数。
         */
        private final AtomicInteger attempts = new AtomicInteger();
        /**
         * 协调测试线程在指定执行阶段等待或继续的门闩。
         */
        private final CountDownLatch receivedTwice = new CountDownLatch(1);
        /**
         * 消息标识。
         */
        private volatile String messageId;
        /**
         * 用于关联同一次操作产生的事件或消息的标识。
         */
        private volatile String correlationId;

        /**
         * 首次消费时模拟失败以验证后续重试。
         *
         * @param event 实际消费的消息
         */
        public void handle(MQEvent event) {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("first delivery fails");
            }
            messageId = event.getMsgId();
            correlationId = event.getCorrelationId();
            receivedTwice.countDown();
        }
    }

    /** 让两个工作线程竞争同一个回执，重新领取后只能使用新回执完成删除。 */
    @Test
    void competingRequeuesRedeliverWithNewReceipt() throws Exception {
        SqsProperties properties = new SqsProperties();
        properties.setEndpointOverride("http://" + SQS.getHost() + ":" + SQS.getMappedPort(9324));
        properties.setAccessKey("test");
        properties.setSecretKey("test");
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try (SqsClient client = properties.client()) {
            String url = client.createQueue(r -> r.queueName("ddd4j-race-" + System.nanoTime())).queueUrl();
            try {
                String id = client.sendMessage(r -> r.queueUrl(url).messageBody("race")).messageId();
                Message first = receiveOne(client, url);
                assertEquals(id, first.messageId());
                SqsAcknowledgment receipt = new SqsAcknowledgment(client, first, url, true);
                CyclicBarrier ready = new CyclicBarrier(2);
                Callable<Boolean> attempt = () -> {
                    ready.await(5, TimeUnit.SECONDS);
                    try {
                        receipt.nack(true);
                        return true;
                    } catch (UnsupportedOperationException duplicate) {
                        return false;
                    }
                };
                Future<Boolean> left = workers.submit(attempt);
                Future<Boolean> right = workers.submit(attempt);
                assertNotEquals(left.get(10, TimeUnit.SECONDS), right.get(10, TimeUnit.SECONDS));
                assertTrue(receipt.isAcknowledged());
                Message retry = receiveOne(client, url);
                assertEquals(id, retry.messageId());
                assertEquals(first.body(), retry.body());
                assertNotEquals(first.receiptHandle(), retry.receiptHandle());
                assertThrows(UnsupportedOperationException.class, receipt::ack);
                new SqsAcknowledgment(client, retry, url, true).ack();
                awaitQueueEmpty(client, url);
            } finally {
                client.deleteQueue(r -> r.queueUrl(url));
            }
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static Message receiveOne(SqsClient client, String url) {
        List<Message> messages = client.receiveMessage(r -> r.queueUrl(url).maxNumberOfMessages(1)
                .waitTimeSeconds(5).visibilityTimeout(60)).messages();
        assertEquals(1, messages.size());
        return messages.get(0);
    }

    @Test
    void visibilityExpiryAllowsOneNewOwner() throws Exception {
        SqsProperties properties = new SqsProperties();
        properties.setEndpointOverride("http://" + SQS.getHost() + ":" + SQS.getMappedPort(9324));
        properties.setAccessKey("test");
        properties.setSecretKey("test");
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try (SqsClient client = properties.client()) {
            String url = client.createQueue(r -> r.queueName("ddd4j-race-" + System.nanoTime())).queueUrl();
            try {
                String id = client.sendMessage(r -> r.queueUrl(url).messageBody("race")).messageId();
                Message first = client.receiveMessage(r -> r.queueUrl(url).maxNumberOfMessages(1)
                        .visibilityTimeout(1).waitTimeSeconds(5)).messages().get(0);
                assertEquals(id, first.messageId());
                CyclicBarrier start = new CyclicBarrier(2);
                Callable<List<Message>> receive = () -> {
                    start.await(5, TimeUnit.SECONDS);
                    return client.receiveMessage(r -> r.queueUrl(url).maxNumberOfMessages(1)
                            .visibilityTimeout(60).waitTimeSeconds(5)).messages();
                };
                Future<List<Message>> left = workers.submit(receive);
                Future<List<Message>> right = workers.submit(receive);
                List<Message> a = left.get(12, TimeUnit.SECONDS);
                List<Message> b = right.get(12, TimeUnit.SECONDS);
                assertEquals(1, a.size() + b.size());
                Message retry = (a.isEmpty() ? b : a).get(0);
                assertEquals(id, retry.messageId());
                assertEquals(first.body(), retry.body());
                assertNotEquals(first.receiptHandle(), retry.receiptHandle());
                new SqsAcknowledgment(client, retry, url, true).ack();
                awaitQueueEmpty(client, url);
            } finally {
                client.deleteQueue(r -> r.queueUrl(url));
            }
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
