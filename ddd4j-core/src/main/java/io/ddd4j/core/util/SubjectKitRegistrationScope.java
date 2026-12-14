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
package io.ddd4j.core.util;

import io.ddd4j.core.subject.SubjectProvider;

import java.util.Objects;

/**
 * SubjectKit 静态门面的可恢复注册作用域。
 *
 * <p>运行时适配器既会向 Context SPI 注册 SubjectProvider，也需要为仍在使用
 * {@link SubjectKit} 的业务代码维护同一个 Provider。本作用域在关闭时只恢复自己
 * 持有的注册，避免覆盖应用后续替换的 Provider。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SubjectKitRegistrationScope implements AutoCloseable {

    /**
     * 根据当前调用范围提供认证主体的组件。
     */
    private final SubjectProvider subjectProvider;
    /**
     * 当前注册作用域启动前的认证主体提供器。
     */
    private SubjectProvider previousSubjectProvider;
    /**
     * 当前主体注册是否已经安装。
     */
    private boolean started;

    /**
     * 创建持有指定 SubjectProvider 的登记作用域。
     *
     * @param subjectProvider 本运行时的主体提供者
     */
    public SubjectKitRegistrationScope(SubjectProvider subjectProvider) {
        this.subjectProvider = Objects.requireNonNull(subjectProvider, "subjectProvider must not be null");
    }

    /**
     * 注册当前运行时提供的 SubjectProvider。
     */
    public synchronized void start() {
        if (started) {
            return;
        }
        previousSubjectProvider = SubjectKit.subjectProvider;
        SubjectKit.register(subjectProvider);
        started = true;
    }

    /**
     * 恢复运行时启动前的 SubjectProvider。
     */
    @Override
    public synchronized void close() {
        if (!started) {
            return;
        }
        if (SubjectKit.subjectProvider == subjectProvider) {
            SubjectKit.register(previousSubjectProvider);
        }
        previousSubjectProvider = null;
        started = false;
    }
}
