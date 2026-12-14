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
package io.ddd4j.ddd.clean;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import io.ddd4j.ddd.clean.fixture.domain.IntegrationEventDomain;
import io.ddd4j.ddd.clean.fixture.domain.PortDomain;
import io.ddd4j.ddd.clean.fixture.domain.ServiceLocatorDomain;
import io.ddd4j.ddd.clean.rules.CleanDDDLayerRules;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证新业务领域层与静态服务定位器、集成消息基础设施的边界。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class CleanDDDLayerRulesContractTest {

    /**
     * 领域对象不得直接依赖仓储注册表。
     */
    @Test
    void repositoryRegistryMustNotBeUsedByDomainObjects() {
        JavaClasses classes = new ClassFileImporter().importClasses(ServiceLocatorDomain.class);

        assertThatThrownBy(() -> CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_REPOSITORY_REGISTRY.check(classes))
                .isInstanceOf(AssertionError.class);
        assertThatCode(() -> CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_REPOSITORY_REGISTRY.check(
                new ClassFileImporter().importClasses(PortDomain.class)))
                .doesNotThrowAnyException();
    }

    /**
     * 领域对象不得访问全局上下文。
     */
    @Test
    void globalContextsMustNotBeUsedByDomainObjects() {
        JavaClasses classes = new ClassFileImporter().importClasses(ServiceLocatorDomain.class);

        assertThatThrownBy(() -> CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_CONTEXTS.check(classes))
                .isInstanceOf(AssertionError.class);
        assertThatCode(() -> CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_CONTEXTS.check(
                new ClassFileImporter().importClasses(PortDomain.class)))
                .doesNotThrowAnyException();
    }

    /**
     * 集成事件的发布职责保留在领域对象之外。
     */
    @Test
    void integrationEventPublicationMustStayOutsideDomainObjects() {
        JavaClasses classes = new ClassFileImporter().importClasses(IntegrationEventDomain.class);

        assertThatThrownBy(() -> CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_INTEGRATION_EVENT.check(classes))
                .isInstanceOf(AssertionError.class);
        assertThatCode(() -> CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_INTEGRATION_EVENT.check(
                new ClassFileImporter().importClasses(PortDomain.class)))
                .doesNotThrowAnyException();
    }
}
