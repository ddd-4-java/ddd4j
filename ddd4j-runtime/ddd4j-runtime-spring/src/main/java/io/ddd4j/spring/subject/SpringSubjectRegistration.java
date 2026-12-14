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
package io.ddd4j.spring.subject;

import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.SpiRegistrationScope;
import io.ddd4j.core.subject.SubjectDataProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.core.util.SubjectKit;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Objects;

/**
 * 接入 Spring 应用可选的主体服务，并在关闭时恢复先前的兼容主体入口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SpringSubjectRegistration implements AutoCloseable {

    /**
     * 本次装配注册的当前主体提供器。
     */
    private SubjectProvider registeredSubjectProvider;
    /**
     * 本次装配注册的主体数据提供器。
     */
    private SubjectDataProvider registeredSubjectDataProvider;
    /**
     * 注册前的主体提供器，解除注册时用于恢复。
     */
    private SubjectProvider previousSubjectProvider;
    /**
     * 注册前的主体数据提供器，解除注册时用于恢复。
     */
    private SubjectDataProvider previousSubjectDataProvider;

    /**
     * 仅在 Spring 容器提供主体 Bean 时登记 SPI。
     *
     * @param scope    运行时注册作用域
     * @param provider Spring 主体 Bean 的查找入口
     * @return 应用主体提供器，未配置时为空
     */
    public SubjectProvider register(SpiRegistrationScope scope, ObjectProvider<SubjectProvider> provider) {
        SubjectProvider subjectProvider = provider.getIfAvailable();
        if (Objects.nonNull(subjectProvider)) {
            scope.register(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, subjectProvider);
        }
        return subjectProvider;
    }

    /**
     * 在 SPI 启动成功后装配兼容的主体和权限数据入口。
     *
     * @param subjectProvider     应用主体提供器，可为空
     * @param subjectDataProvider 应用权限数据提供器，可为空
     */
    public void installLegacyProviders(SubjectProvider subjectProvider, SubjectDataProvider subjectDataProvider) {
        if (Objects.nonNull(subjectProvider)) {
            previousSubjectProvider = SubjectKit.subjectProvider;
            registeredSubjectProvider = subjectProvider;
            SubjectKit.register(subjectProvider);
        }
        if (Objects.nonNull(subjectDataProvider)) {
            previousSubjectDataProvider = SubjectKit.dataProvider;
            registeredSubjectDataProvider = subjectDataProvider;
            SubjectKit.setDataProvider(subjectDataProvider);
        }
    }

    /**
     * 当兼容入口仍由当前 Spring 运行时持有时恢复先前的提供器。
     */
    @Override
    public void close() {
        if (Objects.equals(SubjectKit.subjectProvider, registeredSubjectProvider)) {
            SubjectKit.register(previousSubjectProvider);
        }
        if (Objects.equals(SubjectKit.dataProvider, registeredSubjectDataProvider)) {
            SubjectKit.setDataProvider(previousSubjectDataProvider);
        }
        registeredSubjectProvider = null;
        registeredSubjectDataProvider = null;
        previousSubjectProvider = null;
        previousSubjectDataProvider = null;
    }
}
