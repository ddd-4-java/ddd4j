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
import io.ddd4j.core.subject.memory.InMemorySubject;
import io.ddd4j.core.subject.memory.InMemorySubjectProvider;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Runtime 契约测试使用的框架无关服务夹具。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class RuntimeFixtures {

    /**
     * 通过实际注册的提供者验证请求主体优先级以及资源键、语言和参数格式。
     *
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
    /**
     * 根据当前调用范围提供认证主体的组件。
     */
    private final SubjectProvider subjectProvider = new InMemorySubjectProvider(new InMemorySubject(event -> {
    }));
    /**
     * 当前运行框架注册的国际化消息提供器。
     */
    private final I18nProvider i18nProvider = I18nProvider.DEFAULT;
    /**
     * 根据命令类型分发写操作的命令总线。
     */
    private final CommandBus commandBus = new DefaultCommandBus(Collections.emptyList());

    /**
     * 提供用于契约测试的领域事件发布器。
     *
     * @return 用于契约测试的领域事件发布器
     */
    public DomainEventPublisher publisher() {
        return publisher;
    }

    /**
     * 提供用于契约测试的主体提供者。
     *
     * @return 用于契约测试的主体提供者
     */
    public SubjectProvider subjectProvider() {
        return subjectProvider;
    }

    /**
     * 提供用于契约测试的国际化提供者。
     *
     * @return 用于契约测试的国际化提供者
     */
    public I18nProvider i18nProvider() {
        return i18nProvider;
    }

    /**
     * 提供用于契约测试的命令总线。
     *
     * @return 用于契约测试的命令总线
     */
    public CommandBus commandBus() {
        return commandBus;
    }

    /**
     * 提供用于契约测试的就绪检查项。
     *
     * @return 用于契约测试的就绪检查项
     */
    public List<ReadinessContributor> readinessContributors() {
        return Collections.unmodifiableList(Arrays.asList(() -> ReadinessResult.ready("runtime-fixture")));
    }

    /**
     * 获取注册的服务键与接口类型。
     *
     * @return 注册的服务键与接口类型
     */
    public Map<String, Class<?>> services() {
        Map<String, Class<?>> services = new java.util.HashMap<>();
        services.put(SpiKeys.DOMAIN_EVENT_PUBLISHER, DomainEventPublisher.class);
        services.put(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class);
        services.put(SpiKeys.I18N_PROVIDER, I18nProvider.class);
        services.put(SpiKeys.COMMAND_BUS, CommandBus.class);
        return Collections.unmodifiableMap(services);
    }
}
