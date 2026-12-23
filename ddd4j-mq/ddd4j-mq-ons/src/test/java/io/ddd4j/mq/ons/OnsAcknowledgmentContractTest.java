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
package io.ddd4j.mq.ons;

import com.aliyun.openservices.ons.api.Action;
import com.aliyun.openservices.ons.api.ConsumeContext;
import com.aliyun.openservices.ons.api.Message;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 通过 <code>mock()</code>、<code>message.getMsgID()</code>、<code>acknowledgment.nack()</code> 验证 <code>OnsAcknowledgmentContract</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class OnsAcknowledgmentContractTest {

    /**
     * 验证<code>acknowledgment.action()</code> 等于 <code>com.aliyun.openservices.ons.api.Action.ReconsumeLater</code>，<code>acknowledgment.isAcknowledged()</code>为真。
     */
    @Test
    void shouldMapNackToProtocolRetryAction() {
        Message message = mock(Message.class);
        when(message.getMsgID()).thenReturn("stable-id");
        OnsAcknowledgment acknowledgment = new OnsAcknowledgment(mock(ConsumeContext.class), message);

        acknowledgment.nack(true);

        assertEquals(com.aliyun.openservices.ons.api.Action.ReconsumeLater, acknowledgment.action());
        assertTrue(acknowledgment.isAcknowledged());
    }

    /** 消费线程一旦看见终态，就必须看见负确认发布的重投动作。 */
    @Test
    void terminalStatePublishesRetryAtomically() throws Exception {
        Message message = new Message("test", "retry", new byte[]{1});
        ConsumeContext context = new ConsumeContext();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            for (int round = 0; round < 2000; round++) {
                OnsAcknowledgment token = new OnsAcknowledgment(context, message);
                assertFalse(token.isAcknowledged());
                assertEquals(Action.CommitMessage, token.action());
                Future<?> attempt = worker.submit(() -> token.nack(true));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!token.isAcknowledged() && System.nanoTime() < deadline) {
                    Thread.yield();
                }
                assertTrue(token.isAcknowledged());
                assertEquals(Action.ReconsumeLater, token.action());
                attempt.get(5, TimeUnit.SECONDS);
                assertThrows(UnsupportedOperationException.class, token::ack);
                assertEquals(Action.ReconsumeLater, token.action());
            }
        } finally {
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    /** 消费端竞争提交与重投时，仅获胜操作决定 SDK 回调值。 */
    @Test
    void competingCommitAndRetrySelectOneAction() throws Exception {
        OnsAcknowledgment token = new OnsAcknowledgment(new ConsumeContext(),
                new Message("test", "race", new byte[]{1}));
        CyclicBarrier ready = new CyclicBarrier(2);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> commit = workers.submit(() -> attempt(ready, token::ack));
            Future<Boolean> retry = workers.submit(() -> attempt(ready, () -> token.nack(true)));
            boolean committed = commit.get(10, TimeUnit.SECONDS);
            assertNotEquals(committed, retry.get(10, TimeUnit.SECONDS));
            assertTrue(token.isAcknowledged());
            assertEquals(committed ? Action.CommitMessage : Action.ReconsumeLater, token.action());
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static boolean attempt(CyclicBarrier ready, Runnable operation) throws Exception {
        ready.await(5, TimeUnit.SECONDS);
        try {
            operation.run();
            return true;
        } catch (UnsupportedOperationException lostRace) {
            return false;
        }
    }

    @Test
    void retryDeliveryHasIndependentDecision() {
        Message message = new Message("test", "retry", new byte[]{1});
        OnsAcknowledgment first = new OnsAcknowledgment(new ConsumeContext(), message);
        first.nack(true);
        OnsAcknowledgment retry = new OnsAcknowledgment(new ConsumeContext(), message);
        assertFalse(retry.isAcknowledged());
        assertThrows(UnsupportedOperationException.class, first::ack);
        retry.ack();
        assertThrows(UnsupportedOperationException.class, () -> retry.nack(true));
        assertEquals(Action.ReconsumeLater, first.action());
        assertEquals(Action.CommitMessage, retry.action());
    }
}
