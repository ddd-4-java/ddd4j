/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package io.ddd4j.spring.repository.legacy;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * 为 Spring JPA 投影检查点集成测试提供的启动配置。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = SpringJpaProjectionPosition.class)
@EnableJpaRepositories(basePackageClasses = SpringJpaProjectionPositionDataRepository.class)
@Import(SpringJpaProjectionPositionRepository.class)
class SpringJpaProjectionPositionTestApp {
}
