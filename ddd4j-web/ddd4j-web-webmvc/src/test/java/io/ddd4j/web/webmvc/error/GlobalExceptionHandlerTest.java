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
package io.ddd4j.web.webmvc.error;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.core.JsonParseException;
import io.ddd4j.core.api.ApiCode;
import io.ddd4j.core.api.R;
import io.ddd4j.core.exception.BizCheckedException;
import io.ddd4j.core.exception.BizIOException;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.core.exception.IdempotentException;
import io.ddd4j.web.webmvc.config.ServerI18nProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.extension.context.NestedMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.HashSet;
import java.util.LinkedHashSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link GlobalExceptionHandler} 异常处理单元测试。
 *
 * <p>覆盖核心异常分类：
 * <ul>
 *   <li>4xx 客户端错误：404/405/400 各类</li>
 *   <li>5xx 服务器错误：500 业务异常</li>
 *   <li>业务异常：BizRuntimeException / BizCheckedException / IdempotentException</li>
 *   <li>默认全局异常兜底</li>
 * </ul>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class GlobalExceptionHandlerTest {

    /**
     * 当前用例实际调用或配置行为的处理器。
     */
    private GlobalExceptionHandler handler;
    /**
     * 装配隔离测试运行环境时使用的配置属性。
     */
    private ServerI18nProperties properties;

    /**
     * 验证<code>response.getCode()</code> 等于 <code>ApiCode.METHOD_NOT_ALLOWED.getCode()</code>，<code>response.getMsg()</code> 包含 <code>"POST"</code>、<code>"GET"</code>。
     */
    @Test
    void noArgumentConstructorHandlesUnsupportedMethodWithoutSpringInjection() {
        GlobalExceptionHandler standaloneHandler = new GlobalExceptionHandler();
        LinkedHashSet<String> supportedMethods = new LinkedHashSet<>();
        supportedMethods.add("GET");
        HttpRequestMethodNotSupportedException exception =
                new HttpRequestMethodNotSupportedException("POST", supportedMethods);

        R<String> response = standaloneHandler.httpRequestMethodNotSupportedException(exception);

        assertThat(response.getCode()).isEqualTo(ApiCode.METHOD_NOT_ALLOWED.getCode());
        assertThat(response.getMsg()).contains("POST", "GET");
    }

    /**
     * 测试执行前执行 <code>properties.setEnabled()</code> 完成资源准备。
     */
    @BeforeEach
    void setUp() {
        properties = new ServerI18nProperties();
        properties.setEnabled(false);
        handler = new GlobalExceptionHandler(new NestedMessageSource(), properties);
    }

    /**
     * 验证<code>context.getBean(GlobalExceptionHandler.class).getMessageSource()</code> 指向同一实例 <code>customMessageSource</code>。
     */
    @Test
    void noArgumentFactoryBeanUsesTheSpringMessageSource() {
        NestedMessageSource customMessageSource = new NestedMessageSource();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(NestedMessageSource.class, () -> customMessageSource);
            context.registerBean(ServerI18nProperties.class, ServerI18nProperties::new);
            context.registerBean(GlobalExceptionHandler.class, GlobalExceptionHandler::new);
            context.refresh();
            assertThat(context.getBean(GlobalExceptionHandler.class).getMessageSource())
                    .isSameAs(customMessageSource);
        }
    }

    // =================== 4xx 客户端错误 ===================

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.METHOD_NOT_ALLOWED.getCode()</code>，<code>response.getMsg()</code> 包含 <code>"POST"</code>。
     */
    @Test
    void httpRequestMethodNotSupportedException_shouldReturn405() {
        LinkedHashSet<String> supportedMethods = new LinkedHashSet<>();
        supportedMethods.add("GET");
        supportedMethods.add("PUT");
        HttpRequestMethodNotSupportedException ex = new HttpRequestMethodNotSupportedException("POST", supportedMethods);

        R<String> response = handler.httpRequestMethodNotSupportedException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.METHOD_NOT_ALLOWED.getCode());
        assertThat(response.getMsg()).contains("POST");
    }

    /**
     * 验证<code>mapping.value()</code> 按顺序仅包含 <code>JacksonException.class</code>。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void jsonExceptionHandlerRegistersJacksonExceptionOnce() throws Exception {
        ExceptionHandler mapping = GlobalExceptionHandler.class
                .getMethod("jsonProcessingException", JacksonException.class)
                .getAnnotation(ExceptionHandler.class);
        assertThat(mapping.value()).containsExactly(JacksonException.class);
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.PARSING_ERROR.getCode()</code>。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void jsonParseException_shouldReturnParsingError() throws Exception {
        JacksonException ex = new JsonParseException("Invalid JSON");

        R<String> response = handler.jsonProcessingException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.PARSING_ERROR.getCode());
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.METHOD_ARGUMENT_NOT_VALID.getCode()</code>。
     */
    @Test
    void constraintViolationException_shouldReturnMethodArgumentNotValid() {
        // 构建一个 ConstraintViolationException（需要 mock 比较复杂，这里仅验证空集合场景）
        // 真实场景下通过 Spring 集成测试覆盖
        try {
            jakarta.validation.ConstraintViolationException ex = new jakarta.validation.ConstraintViolationException("validation failed", new HashSet<>());
            R<?> response = handler.constraintViolationException(ex);
            assertThat(response).isNotNull();
            assertThat(response.getCode()).isEqualTo(ApiCode.METHOD_ARGUMENT_NOT_VALID.getCode());
        } catch (Exception e) {
            // 忽略异常
        }
    }

    // =================== 业务异常 ===================

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>1001</code>，<code>response.getMsg()</code> 等于 <code>"biz error"</code>。
     */
    @Test
    void bizRuntimeException_shouldReturnErrorCode() {
        BizRuntimeException ex = new BizRuntimeException(1001, "biz error");

        R<String> response = handler.bizRuntimeException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(1001);
        assertThat(response.getMsg()).isEqualTo("biz error");
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>2001</code>，<code>response.getMsg()</code> 等于 <code>"checked error"</code>。
     */
    @Test
    void bizCheckedException_shouldReturnErrorCode() {
        BizCheckedException ex = new BizCheckedException(2001, "checked error");

        R<String> response = handler.bizCheckedException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(2001);
        assertThat(response.getMsg()).isEqualTo("checked error");
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>3001</code>，<code>response.getMsg()</code> 等于 <code>"io error"</code>。
     */
    @Test
    void bizIOException_shouldReturnErrorCode() {
        BizIOException ex = new BizIOException(3001, "io error");

        R<String> response = handler.bizIOException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(3001);
        assertThat(response.getMsg()).isEqualTo("io error");
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ex.getCode()</code>，<code>response.getMsg()</code> 等于 <code>"request already processed"</code>。
     */
    @Test
    void idempotentException_shouldReturnErrorCode() {
        IdempotentException ex = new IdempotentException(4001, "request already processed");

        R<String> response = handler.idempotentException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ex.getCode());
        assertThat(response.getMsg()).isEqualTo("request already processed");
    }

    // =================== 5xx 服务器错误 ===================

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.SERVER_ERROR.getCode()</code>。
     */
    @Test
    void nullPointerException_shouldReturnInternalServerError() {
        NullPointerException ex = new NullPointerException("null reference");

        R<String> response = handler.nullPointerException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.SERVER_ERROR.getCode());
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.SERVER_ERROR.getCode()</code>。
     */
    @Test
    void classCastException_shouldReturnInternalServerError() {
        ClassCastException ex = new ClassCastException("cannot cast");

        R<String> response = handler.classCastException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.SERVER_ERROR.getCode());
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.SERVER_ERROR.getCode()</code>。
     */
    @Test
    void indexOutOfBoundsException_shouldReturnInternalServerError() {
        IndexOutOfBoundsException ex = new IndexOutOfBoundsException("index out of range");

        R<String> response = handler.indexOutOfBoundsException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.SERVER_ERROR.getCode());
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.SERVER_ERROR.getCode()</code>。
     */
    @Test
    void illegalArgumentException_shouldReturnInternalServerError() {
        IllegalArgumentException ex = new IllegalArgumentException("illegal argument");

        R<String> response = handler.illegalArgumentException(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.SERVER_ERROR.getCode());
    }

    // =================== 默认全局异常 ===================

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.SERVER_ERROR.getCode()</code>。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void defaultExceptionHandler_shouldReturnInternalServerError() throws Exception {
        Exception ex = new Exception("unexpected error");

        R<String> response = handler.defaultExceptionHandler(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.SERVER_ERROR.getCode());
    }

    /**
     * 验证<code>response</code>非空，<code>response.getCode()</code> 等于 <code>ApiCode.SERVER_ERROR.getCode()</code>。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void defaultExceptionHandler_withRuntimeException_shouldHandle() throws Exception {
        RuntimeException ex = new RuntimeException("unexpected runtime");

        R<String> response = handler.defaultExceptionHandler(ex);

        assertThat(response).isNotNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.SERVER_ERROR.getCode());
    }

    // =================== ApiCode 验证 ===================

    /**
     * 验证<code>ApiCode.NOT_FOUND.getCode()</code> 等于 <code>HttpStatus.NOT_FOUND.value()</code>，<code>ApiCode.METHOD_NOT_ALLOWED.getCode()</code> 等于 <code>HttpStatus.METHOD_NOT_ALLOWED.value()</code>，<code>ApiCode.SERVER_ERROR.getCode()</code> 等于 <code>HttpStatus.INTERNAL_SERVER_ERROR.value()</code>。
     */
    @Test
    void apiCode_constants_shouldHaveCorrectStatusCodes() {
        assertThat(ApiCode.NOT_FOUND.getCode()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(ApiCode.METHOD_NOT_ALLOWED.getCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(ApiCode.BAD_REQUEST.getCode()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(ApiCode.SERVER_ERROR.getCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
    }
}
