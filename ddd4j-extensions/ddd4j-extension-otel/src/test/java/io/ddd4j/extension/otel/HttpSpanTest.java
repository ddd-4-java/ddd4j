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
package io.ddd4j.extension.otel;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link HttpSpan} HTTP SERVER span 工具测试（无 SDK 依赖，纯行为验证）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class HttpSpanTest {

    /**
     * 测试执行前执行 <code>OpenTelemetrySdkSetter.set()</code>、<code>OpenTelemetry.noop()</code> 完成资源准备。
     */
    @BeforeEach
    void setUp() {
        OpenTelemetrySdkSetter.set(OpenTelemetry.noop());
    }

    /**
     * 测试结束后执行 <code>OpenTelemetrySdkSetter.set()</code>、<code>OpenTelemetry.noop()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void tearDown() {
        OpenTelemetrySdkSetter.set(OpenTelemetry.noop());
    }

    /**
     * 验证<code>span</code>非空，<code>span.getSpanContext().isValid()</code>为假。
     */
    @Test
    void serverSpan_shouldReturnInvalidWhenOtelNotAvailable() {
        Span span = HttpSpan.serverSpan("GET", "/api/users", io.opentelemetry.context.Context.current());
        assertThat(span).isNotNull();
        assertThat(span.getSpanContext().isValid()).isFalse();
    }

    /**
     * 验证<code>ctx</code>非空。
     */
    @Test
    void extractContext_withNullHeaders_shouldReturnCurrentContext() {
        io.opentelemetry.context.Context ctx = HttpSpan.extractContext(null);
        assertThat(ctx).isNotNull();
    }

    /**
     * 验证<code>ctx</code>非空。
     */
    @Test
    void extractContext_withEmptyHeaders_shouldReturnCurrentContext() {
        Map<String, String> headers = new HashMap<>();
        io.opentelemetry.context.Context ctx = HttpSpan.extractContext(headers);
        assertThat(ctx).isNotNull();
    }

    /**
     * 验证<code>ctx</code>非空。
     */
    @Test
    void extractContext_withTraceparent_shouldNotThrow() {
        Map<String, String> headers = new HashMap<>();
        headers.put("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");

        io.opentelemetry.context.Context ctx = HttpSpan.extractContext(headers);
        assertThat(ctx).isNotNull();
    }

    /**
     * 验证<code>true</code>为真。
     */
    @Test
    void endServerSpan_withNullSpan_shouldNotThrow() {
        HttpSpan.endServerSpan(null, 200);
        HttpSpan.endServerSpan(null, 500);
        assertThat(true).isTrue();
    }

    /**
     * 验证<code>true</code>为真。
     */
    @Test
    void endServerSpan_withInvalidSpan_shouldNotThrow() {
        HttpSpan.endServerSpan(Span.getInvalid(), 404);
        assertThat(true).isTrue();
    }

    /**
     * 验证<code>true</code>为真。
     */
    @Test
    void recordError_withNullSpan_shouldNotThrow() {
        HttpSpan.recordError(null, new RuntimeException("test"));
        assertThat(true).isTrue();
    }

    /**
     * 验证<code>true</code>为真。
     */
    @Test
    void recordError_withNullThrowable_shouldNotThrow() {
        HttpSpan.recordError(Span.getInvalid(), null);
        assertThat(true).isTrue();
    }

    /**
     * 验证<code>true</code>为真。
     */
    @Test
    void injectContext_withNullHeaders_shouldNotThrow() {
        HttpSpan.injectContext(null);
        assertThat(true).isTrue();
    }

    /**
     * 验证<code>headers</code>非空。
     */
    @Test
    void injectContext_withEmptyHeaders_shouldNotThrow() {
        Map<String, String> headers = new HashMap<>();
        HttpSpan.injectContext(headers);
        assertThat(headers).isNotNull();
    }

    /**
     * 验证<code>scope</code>非空。
     */
    @Test
    void makeCurrent_withInvalidSpan_shouldReturnNoopScope() {
        io.opentelemetry.context.Scope scope = HttpSpan.makeCurrent(Span.getInvalid());
        assertThat(scope).isNotNull();
        scope.close();
    }

    /**
     * 验证<code>scope</code>非空。
     */
    @Test
    void makeCurrent_withNullSpan_shouldReturnNoopScope() {
        io.opentelemetry.context.Scope scope = HttpSpan.makeCurrent(null);
        assertThat(scope).isNotNull();
        scope.close();
    }

    /**
     * 验证<code>HttpSpan.ATTR_HTTP_METHOD.getKey()</code> 等于 <code>"http.request.method"</code>，<code>HttpSpan.ATTR_HTTP_ROUTE.getKey()</code> 等于 <code>"http.route"</code>，<code>HttpSpan.ATTR_DDD4J_TENANT_ID.getKey()</code> 等于 <code>"ddd4j.tenant.id"</code>。
     */
    @Test
    void attributeKeys_shouldHaveCorrectNames() {
        assertThat(HttpSpan.ATTR_HTTP_METHOD.getKey()).isEqualTo("http.request.method");
        assertThat(HttpSpan.ATTR_HTTP_ROUTE.getKey()).isEqualTo("http.route");
        assertThat(HttpSpan.ATTR_HTTP_STATUS.getKey()).isEqualTo("http.response.status_code");
        assertThat(HttpSpan.ATTR_URL_PATH.getKey()).isEqualTo("url.path");
        assertThat(HttpSpan.ATTR_CLIENT_IP.getKey()).isEqualTo("client.address");
        assertThat(HttpSpan.ATTR_DDD4J_REQUEST_ID.getKey()).isEqualTo("ddd4j.request.id");
        assertThat(HttpSpan.ATTR_DDD4J_TENANT_ID.getKey()).isEqualTo("ddd4j.tenant.id");
    }
}
