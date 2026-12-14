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
package io.ddd4j.spring.repository.jpa;

import io.ddd4j.data.event.store.jpa.entity.ProjectionPositionEntity;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.boot.autoconfigure.orm.jpa.EntityManagerFactoryBuilderCustomizer;

/**
 * 集成测试引导应用（Task 7.2，H2 内存库 IT 用）。
 *
 * <p>实体扫描限定为 {@link ProjectionPositionEntity}，验证只使用检查点的应用无需注册事件实体。
 * Spring Data 从 {@link SpringDataProjectionPositionRepository} 所在包发现接口，
 * 再将代理注入显式声明的 {@link JpaProjectionPositionRepository}。
 *
 * <p>数据源由 {@code application-test.yml}（H2 内存库，MODE=PostgreSQL）提供。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = ProjectionPositionEntity.class)
@EnableJpaRepositories(basePackageClasses = SpringDataProjectionPositionRepository.class)
class TestApp {

    /**
     * 将共用实体包的扫描结果限定在本测试使用的检查点实体。
     *
     * @return 仅接受检查点实体全名的过滤器
     */
    @Bean
    EntityManagerFactoryBuilderCustomizer projectionEntityFilter() {
        return builder -> builder.setPersistenceUnitPostProcessors(unit ->
                unit.getManagedClassNames().removeIf(name -> !ProjectionPositionEntity.class.getName().equals(name)));
    }

    /**
     * 使用真实 Spring Data 代理组装检查点仓储。
     *
     * @param repository 投影位置的 Spring Data 仓储
     * @return 显式注册的检查点适配器
     */
    @Bean
    JpaProjectionPositionRepository jpaProjectionPositionRepository(SpringDataProjectionPositionRepository repository) {
        return new JpaProjectionPositionRepository(repository);
    }
}
