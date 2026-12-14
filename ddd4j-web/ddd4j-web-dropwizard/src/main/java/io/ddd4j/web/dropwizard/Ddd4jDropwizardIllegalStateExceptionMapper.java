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
package io.ddd4j.web.dropwizard;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import java.util.Objects;

/**
 * 覆盖 Dropwizard 默认的 500 映射，将非法领域状态交给 ddd4j 统一翻译为 409。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class Ddd4jDropwizardIllegalStateExceptionMapper implements ExceptionMapper<IllegalStateException> {

    /**
     * 执行实际异常转换的框架映射器。
     */
    private final Ddd4jDropwizardExceptionMapper delegate;

    /**
     * 使用默认 ddd4j 异常映射器。
     */
    public Ddd4jDropwizardIllegalStateExceptionMapper() {
        this(new Ddd4jDropwizardExceptionMapper());
    }

    /**
     * 使用指定委托处理非法状态异常。
     *
     * @param delegate ddd4j 异常映射器
     */
    public Ddd4jDropwizardIllegalStateExceptionMapper(Ddd4jDropwizardExceptionMapper delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
    }

    /**
     * 把异常交给共用框架映射器生成 HTTP 错误响应。
     *
     * @param exception 待映射的请求异常
     * @return 由共用映射器返回的 HTTP 响应
     */
    @Override
    public Response toResponse(IllegalStateException exception) {
        return delegate.toResponse(exception);
    }
}
