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
package io.ddd4j.web.webflux;

import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.web.core.context.WebContextScope;
import io.ddd4j.web.core.context.WebRequestContext;
import lombok.experimental.UtilityClass;
import reactor.core.publisher.Mono;

import java.util.function.Supplier;

/**
 * 从 Reactor Context 读取 ddd4j 请求级状态。
 */
@UtilityClass
public class Ddd4jWebFluxContext {

    /** \u5728\u6846\u67b6\u8bf7\u6c42\u4e2d\u4fdd\u5b58 DDD4J \u8bf7\u6c42\u4e0a\u4e0b\u6587\u7684\u952e\u3002 */
    static final Class<WebRequestContext> REQUEST_CONTEXT_KEY = WebRequestContext.class;
    /** \u5728\u6846\u67b6\u8bf7\u6c42\u4e2d\u4fdd\u5b58\u8ba4\u8bc1\u4e3b\u4f53\u7684\u952e\u3002 */
    static final Class<Subject> SUBJECT_KEY = Subject.class;

    /**
     * \u8bfb\u53d6\u5f53\u524d Reactor \u4e0a\u4e0b\u6587\u4e2d\u7684 Web \u8bf7\u6c42\u72b6\u6001\u3002
     * @return \u8bf7\u6c42\u72b6\u6001\uff0c\u672a\u7ed1\u5b9a\u65f6\u4e3a\u7a7a\u6d41
     */
    public Mono<WebRequestContext> currentRequest() {
        return Mono.deferContextual(context -> Mono.justOrEmpty(context.getOrEmpty(REQUEST_CONTEXT_KEY)));
    }

    /**
     * \u8bfb\u53d6\u5f53\u524d Reactor \u4e0a\u4e0b\u6587\u4e2d\u7684\u4e3b\u4f53\u3002
     * @return \u4e3b\u4f53\uff0c\u672a\u7ed1\u5b9a\u65f6\u4e3a\u7a7a\u6d41
     */
    public Mono<Subject> currentSubject() {
        return Mono.deferContextual(context -> Mono.justOrEmpty(context.getOrEmpty(SUBJECT_KEY)));
    }

    /**
     * 在订阅线程执行同步领域调用，绑定该订阅的请求语言和已认证主体，调用结束即恢复。
     *
     * @param operation 同步操作；阻塞操作由调用方选择适当的调度器
     * @param <T> 领域操作结果类型
     * @return 领域操作结果，缺少请求上下文或操作返回 null 时为空流
     */
    public <T> Mono<T> withRequestContext(Supplier<T> operation) {
        return Mono.deferContextual(context -> {
            if (!context.hasKey(REQUEST_CONTEXT_KEY)) {
                return Mono.empty();
            }
            try (WebContextScope ignored = WebContextScope.open(context.get(REQUEST_CONTEXT_KEY))) {
                context.<Subject>getOrEmpty(SUBJECT_KEY).ifPresent(ThreadContext::bind);
                return Mono.justOrEmpty(operation.get());
            }
        });
    }
}
