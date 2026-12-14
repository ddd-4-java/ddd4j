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
package io.ddd4j.web.micronaut;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.web.core.context.WebContextScope;
import io.ddd4j.web.core.context.WebRequestContext;
import io.micronaut.http.context.ServerRequestContext;

import java.util.Objects;
import java.util.Optional;

/**
 * 通过 Micronaut PropagatedContext 传播 ddd4j 请求上下文。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class Ddd4jMicronautContext {

    /** 保存 <code>Ddd4jMicronautContext.class.getName()</code>，供 <code>Ddd4jMicronautContext</code> 的处理流程复用。 */
    static final String REQUEST_ATTRIBUTE = Ddd4jMicronautContext.class.getName();

    /** 保存 <code>CURRENT</code> 对应的 <code>ThreadLocal&lt;Ddd4jMicronautContext&gt;</code> 数据。 */
    private static final ThreadLocal<Ddd4jMicronautContext> CURRENT = new ThreadLocal<>();

    /**
     * 当前 HTTP 请求解析后用于跨层传递的上下文。
     */
    private final WebRequestContext requestContext;
    /**
     * 当前请求所绑定的主体操作入口。
     */
    private final Optional<Subject> subject;

    /**
     * 构造可传播的请求上下文。
     *
     * @param requestContext Web 请求上下文
     * @param subject        当前主体，可为空
     */
    @JsonCreator
    public Ddd4jMicronautContext(@JsonProperty("requestContext") WebRequestContext requestContext,
                                  @JsonProperty("subject") Optional<Subject> subject) {
        this.requestContext = Objects.requireNonNull(requestContext, "requestContext must not be null");
        this.subject = Objects.requireNonNull(subject, "subject must not be null");
    }

    /**
     * 获取当前 Micronaut 传播上下文中的请求上下文。
     *
     * @return 当前请求上下文，可为空
     */
    public static Optional<Ddd4jMicronautContext> current() {
        Ddd4jMicronautContext current = CURRENT.get();
        if (Objects.nonNull(current)) {
            return Optional.of(current);
        }
        return ServerRequestContext.currentRequest()
                .flatMap(request -> request.getAttribute(REQUEST_ATTRIBUTE, Ddd4jMicronautContext.class));
    }

    /**
     * 执行 <code>set</code>，调用 <code>CURRENT.set</code>。
     *
     * @param context 传入此操作的 <code>Ddd4jMicronautContext</code> 类型 <code>context</code>
     */
    public static void set(Ddd4jMicronautContext context) {
        CURRENT.set(context);
    }

    /** 执行 <code>clear</code>，调用 <code>CURRENT.remove</code>。 */
    public static void clear() {
        CURRENT.remove();
    }

    /**
     * 执行 <code>current Thread Context</code>，调用 <code>CURRENT.get</code>。
     *
     * @return 返回表达式 <code>CURRENT.get()</code>
     */
    static Ddd4jMicronautContext currentThreadContext() {
        return CURRENT.get();
    }

    /**
     * 执行 <code>restore</code> 对应的处理。
     *
     * @param previous 传入此操作的 <code>Ddd4jMicronautContext</code> 类型 <code>previous</code>
     */
    static void restore(Ddd4jMicronautContext previous) {
        if (Objects.isNull(previous)) {
            clear();
        } else {
            set(previous);
        }
    }

    /**
     * 获取 Web 请求上下文。
     *
     * @return Web 请求上下文
     */
    @JsonProperty("requestContext")
    public WebRequestContext requestContext() {
        return requestContext;
    }

    /**
     * 获取当前主体。
     *
     * @return 可选主体
     */
    @JsonProperty("subject")
    public Optional<Subject> subject() {
        return subject;
    }

    /**
     * 读取<code>scope</code> 的当前值。
     *
     * @return 返回表达式 <code>scope</code>
     */
    public WebContextScope openContext() {
        WebContextScope scope = WebContextScope.open(requestContext);
        subject.ifPresent(ThreadContext::bind);
        return scope;
    }

    /**
     * 获取 Web 请求上下文的 JavaBean 访问方法。
     *
     * @return Web 请求上下文
     */
    public WebRequestContext getRequestContext() {
        return requestContext;
    }

    /**
     * 获取当前主体的 JavaBean 访问方法。
     *
     * @return 可选主体
     */
    public Optional<Subject> getSubject() {
        return subject;
    }

    /**
     * 根据<code>requestContext</code>、<code>subject</code>比较对象的值是否相等。
     *
     * <p>只比较运行时类型相同的对象。</p>
     *
     * @param obj 用来比较或转换的输入对象
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (Objects.isNull(obj) || getClass() != obj.getClass()) {
            return false;
        }
        Ddd4jMicronautContext other = (Ddd4jMicronautContext) obj;
        return Objects.equals(requestContext, other.requestContext)
                && Objects.equals(subject, other.subject);
    }

    /**
     * 计算与对象相等条件一致的哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        int result = Objects.hashCode(requestContext);
        result = 31 * result + Objects.hashCode(subject);
        return result;
    }

    /**
     * 生成用于调试和日志的对象描述，包含<code>requestContext</code>、<code>subject</code>。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "Ddd4jMicronautContext[requestContext=" + requestContext + ", subject=" + subject + "]";
    }
}
