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
package io.ddd4j.dropwizard.event;

import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 验证 <code>DropwizardDomainEventPublisher</code> 在<code>constructor</code>等操作中的行为契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class DropwizardDomainEventPublisherTest {

    /**
     * 在测试框架中执行 <code>mock()</code>、<code>Arrays.asList()</code>、<code>publisher.publish()</code>，验证该场景。
     */
    @Test
    void publishNotifiesAllListeners() {
        Consumer<Object> first = mock(Consumer.class);
        Consumer<Object> second = mock(Consumer.class);
        DropwizardDomainEventPublisher publisher =
                new DropwizardDomainEventPublisher(Arrays.asList(first, second));

        publisher.publish((Object) "payload");

        verify(first).accept("payload");
        verify(second).accept("payload");
    }

    /**
     * 验证未调用 <code>listener</code>。
     */
    @Test
    void publishSkipsNullEvent() {
        Consumer<Object> listener = mock(Consumer.class);
        DropwizardDomainEventPublisher publisher =
                new DropwizardDomainEventPublisher(Collections.singletonList(listener));

        publisher.publish((Object) null);

        org.mockito.Mockito.verifyNoInteractions(listener);
    }

    /**
     * 在测试框架中执行 <code>mock()</code>、<code>Collections.singletonList()</code>、<code>publisher.publish()</code>，验证该场景。
     */
    @Test
    void publishDomainEventNotifiesListeners() {
        Consumer<Object> listener = mock(Consumer.class);
        DropwizardDomainEventPublisher publisher =
                new DropwizardDomainEventPublisher(Collections.singletonList(listener));
        DomainEvent<EntityId> event = new DomainEvent<EntityId>("orders.created") {
        };

        publisher.publish(event);

        verify(listener).accept(event);
    }

    /**
     * 验证被测调用 抛出 <code>NullPointerException.class</code>。
     */
    @Test
    void constructorRejectsNullAndSnapshotsListeners() {
        assertThrows(NullPointerException.class, () -> new DropwizardDomainEventPublisher(null));
        assertThrows(NullPointerException.class,
                () -> new DropwizardDomainEventPublisher(Collections.singletonList(null)));

        List<Consumer<Object>> mutable = new ArrayList<>();
        Consumer<Object> lateListener = mock(Consumer.class);
        DropwizardDomainEventPublisher publisher = new DropwizardDomainEventPublisher(mutable);
        mutable.add(lateListener);

        publisher.publish((Object) "payload");
        org.mockito.Mockito.verifyNoInteractions(lateListener);
    }
}
