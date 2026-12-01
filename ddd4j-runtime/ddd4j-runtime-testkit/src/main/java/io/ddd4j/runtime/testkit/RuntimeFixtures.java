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
package io.ddd4j.runtime.testkit;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import java.util.Locale;
import org.junit.jupiter.api.Assertions;

import io.ddd4j.cache.subject.InMemorySubject;
import io.ddd4j.cache.subject.InMemorySubjectProvider;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.core.cqrs.command.DefaultCommandBus;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.ddd.event.EntityId;
import io.ddd4j.core.health.ReadinessContributor;
import io.ddd4j.core.health.ReadinessResult;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Runtime 契约测试使用的框架无关服务夹具。
 */
public final class RuntimeFixtures {

    /**
     * 通过实际注册的提供者验证请求主体优先级以及资源键、语言和参数格式。
     * @param messages 运行时的消息提供者
     * @param subjects 运行时的主体提供者
     */
    public static void assertRequestProviders(I18nProvider messages, SubjectProvider subjects) {
        Subject bound = new RuntimeFixtures().subjectProvider().getSubject();
        try (ThreadContext.Scope ignored = ThreadContext.open(java.util.Collections.singletonMap(ContextConstants.LOCALE, Locale.GERMANY))) {
            ThreadContext.bind(bound);
            Assertions.assertSame(bound, subjects.getSubject());
            Assertions.assertEquals("Preis 1.234,50", messages.getMessage("ddd4j.runtime.price", 1234.5));
            Assertions.assertEquals("unknown {}", messages.getMessage("unknown {}", "value"));
            Assertions.assertNull(messages.getMessage(null));
        }
    }

    /**
     * 将领域事件交给运行时分发的发布器。
     */
    private final DomainEventPublisher publisher = new DomainEventPublisher() {
        @Override
        public <ID extends EntityId> void publish(DomainEvent<ID> event) {
            // Contract tests only verify registration and lifecycle.
        }
    };
    /** \u6839\u636e\u5f53\u524d\u8c03\u7528\u8303\u56f4\u63d0\u4f9b\u8ba4\u8bc1\u4e3b\u4f53\u7684\u7ec4\u4ef6\u3002 */
    private final SubjectProvider subjectProvider = new InMemorySubjectProvider(new InMemorySubject(event -> {
    }));
    /** \u5f53\u524d\u8fd0\u884c\u6846\u67b6\u6ce8\u518c\u7684\u56fd\u9645\u5316\u6d88\u606f\u63d0\u4f9b\u5668\u3002 */
    private final I18nProvider i18nProvider = I18nProvider.DEFAULT;
    /** \u6839\u636e\u547d\u4ee4\u7c7b\u578b\u5206\u53d1\u5199\u64cd\u4f5c\u7684\u547d\u4ee4\u603b\u7ebf\u3002 */
    private final CommandBus commandBus = new DefaultCommandBus(Collections.emptyList());

    /** @return \u7528\u4e8e\u5951\u7ea6\u6d4b\u8bd5\u7684\u9886\u57df\u4e8b\u4ef6\u53d1\u5e03\u5668 */
    public DomainEventPublisher publisher() {
        return publisher;
    }

    /** @return \u7528\u4e8e\u5951\u7ea6\u6d4b\u8bd5\u7684\u4e3b\u4f53\u63d0\u4f9b\u8005 */
    public SubjectProvider subjectProvider() {
        return subjectProvider;
    }

    /** @return \u7528\u4e8e\u5951\u7ea6\u6d4b\u8bd5\u7684\u56fd\u9645\u5316\u63d0\u4f9b\u8005 */
    public I18nProvider i18nProvider() {
        return i18nProvider;
    }

    /** @return \u7528\u4e8e\u5951\u7ea6\u6d4b\u8bd5\u7684\u547d\u4ee4\u603b\u7ebf */
    public CommandBus commandBus() {
        return commandBus;
    }

    /** @return \u7528\u4e8e\u5951\u7ea6\u6d4b\u8bd5\u7684\u5c31\u7eea\u68c0\u67e5\u9879 */
    public List<ReadinessContributor> readinessContributors() {
        return Collections.unmodifiableList(Arrays.asList(() -> ReadinessResult.ready("runtime-fixture")));
    }

    /** @return \u6ce8\u518c\u7684\u670d\u52a1\u952e\u4e0e\u63a5\u53e3\u7c7b\u578b */
    public Map<String, Class<?>> services() {
        Map<String, Class<?>> services = new java.util.HashMap<>();
        services.put(SpiKeys.DOMAIN_EVENT_PUBLISHER, DomainEventPublisher.class);
        services.put(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class);
        services.put(SpiKeys.I18N_PROVIDER, I18nProvider.class);
        services.put(SpiKeys.COMMAND_BUS, CommandBus.class);
        return Collections.unmodifiableMap(services);
    }
}
