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
package io.ddd4j.spring.context;


import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.health.ReadinessContributor;
import io.ddd4j.core.health.RuntimeReadinessRegistry;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectDataProvider;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.core.util.I18nKit;
import org.springframework.context.support.StaticMessageSource;
import java.util.Locale;
import io.ddd4j.runtime.testkit.AbstractRuntimeContractTest;
import io.ddd4j.runtime.testkit.RuntimeContract;
import io.ddd4j.runtime.testkit.RuntimeContractAdapter;
import io.ddd4j.runtime.testkit.RuntimeFixtures;
import io.ddd4j.spring.config.SpringCoreConfig;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 实现 <code>AbstractRuntimeContractTest</code>，供测试调用 <code>createRuntime()</code> 并观察结果。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SpringRuntimeContractTest extends AbstractRuntimeContractTest {

    /**
     * 原生 Spring 消息源可直接供静态门面使用，缺少资源时仍保留业务文案。
     */
    @Test
    void usesTheApplicationMessageSourceWithoutAProviderBean() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            StaticMessageSource source = new StaticMessageSource();
            source.addMessage("orders", Locale.GERMANY, "Bestellung {0}");
            context.getBeanFactory().registerSingleton("messageSource", source);
            context.registerBean(SpringContextBridge.class);
            context.refresh();
            assertEquals("Bestellung 42", I18nKit.get(Locale.GERMANY, "orders", 42));
            assertEquals("missing {}", I18nKit.get("missing {}", 42));
        }
    }

    /**
     * 仅声明 Subject Bean 的应用仍能通过静态门面和认证 SPI 获取同一后端。
     */
    @Test
    void resolvesApplicationSubjectWithoutExplicitProvider() {
        Subject subject = new RuntimeFixtures().subjectProvider().getSubject();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(Subject.class, () -> subject);
            context.registerBean(SpringContextBridge.class);
            context.refresh();
            RuntimeFixtures.assertRequestProviders(BaseContext.get(SpiKeys.I18N_PROVIDER, I18nProvider.class).orElseThrow(AssertionError::new),
                    BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).orElseThrow(AssertionError::new));
            assertSame(subject, SubjectKit.getSubject());
            assertSame(subject, BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class)
                    .orElseThrow(AssertionError::new).getSubject());
        }
    }

    /**
     * 应用未提供主体 Bean 时允许主体缺省。
     */
    @Test
    void bridgeKeepsSubjectOptionalWhenApplicationProvidesNoBean() {
        Optional<SubjectProvider> previousSpi = BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class);
        SubjectProvider previousSubject = SubjectKit.subjectProvider;

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(SpringContextBridge.class)) {
            assertEquals(0, context.getBeanNamesForType(SubjectProvider.class).length);
            assertEquals(previousSpi, BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class));
            assertSame(previousSubject, SubjectKit.subjectProvider);
        }
    }

    /**
     * 桥接组件关闭后恢复原有主体及主体数据提供器。
     */
    @Test
    void bridgeRestoresLegacySubjectAndDataProvidersOnClose() {
        SubjectProvider previousSubject = SubjectKit.subjectProvider;
        SubjectDataProvider previousData = SubjectKit.dataProvider;
        SubjectProvider applicationSubject = new RuntimeFixtures().subjectProvider();
        SubjectDataProvider applicationData = new SubjectDataProvider() { };

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(SpringContextBridge.class);
            context.registerBean(SubjectProvider.class, () -> applicationSubject);
            context.registerBean(SubjectDataProvider.class, () -> applicationData);
            context.refresh();

            assertSame(applicationSubject, SubjectKit.subjectProvider);
            assertSame(applicationData, SubjectKit.dataProvider);
        }

        assertSame(previousSubject, SubjectKit.subjectProvider);
        assertSame(previousData, SubjectKit.dataProvider);
    }

    /**
     * 为契约测试构造当前框架的运行实例。
     *
     * <p>测试夹具会调用 <code>context.register(SpringCoreConfig.class)</code>、<code>context.registerBean(SpringContextBridge.class)</code>。</p>
     *
     * @return 待验证的运行时适配器
     */
    @Override
    protected RuntimeContract createRuntime() {
        RuntimeFixtures fixtures = new RuntimeFixtures();
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.register(SpringCoreConfig.class);
        context.registerBean(SpringContextBridge.class);
        context.registerBean(DomainEventPublisher.class, fixtures::publisher);
        context.registerBean(SubjectProvider.class, fixtures::subjectProvider);
        context.registerBean(I18nProvider.class, fixtures::i18nProvider);
        context.registerBean(CommandBus.class, fixtures::commandBus);
        context.registerBean(ReadinessContributor.class, () -> fixtures.readinessContributors().get(0));
        return new RuntimeContractAdapter(() -> {
            if (!context.isActive()) {
                context.refresh();
            }
        }, context::close, fixtures.services(),
                () -> context.getBean(RuntimeReadinessRegistry.class).readiness());
    }
}
