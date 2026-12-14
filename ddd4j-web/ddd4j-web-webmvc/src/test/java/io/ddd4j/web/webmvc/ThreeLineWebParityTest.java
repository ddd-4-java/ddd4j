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
package io.ddd4j.web.webmvc;

import feign.Contract;
import feign.RequestLine;
import feign.RequestTemplate;
import feign.Target;
import io.ddd4j.core.api.R;
import io.ddd4j.core.BaseCoreProperties;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.web.webmvc.annotation.FeignHeader;
import io.ddd4j.web.webmvc.config.BaseWebConfig;
import io.ddd4j.web.webmvc.config.ServerI18nProperties;
import io.ddd4j.web.webmvc.error.GlobalExceptionHandler;
import io.ddd4j.web.webmvc.interceptor.BaseWebInterceptor;
import io.ddd4j.web.webmvc.interceptor.FeignHeaderInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static io.ddd4j.core.constant.ContextConstants.SYSTEM_ID;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 同输入验证跨版本 Web 注册与出站 header；不启动外部服务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class ThreeLineWebParityTest {
    /**
     * 调用 <code>MappedInterceptor.class.getMethod()</code> 执行当前夹具操作。
     *
     * @param interceptor 传给 <code>MappedInterceptor.class.getMethod()</code> 的 <code>MappedInterceptor</code> 输入
     * @return 根据测试条件返回的可能值，包括 <code>(String[])MappedInterceptor.class.getMethod("getIncludePathPatterns").invoke(interceptor)</code>、<code>(String[])MappedInterceptor.class.getMethod("getPathPatterns").invoke(interceptor)</code>
     * @throws Exception 反射访问被测成员时失败
     */
    private static String[] includedPatterns(MappedInterceptor interceptor) throws Exception {
        // Spring 7 移除了旧 getter，测试观察同一注册结果。
        try {
            return (String[]) MappedInterceptor.class.getMethod("getIncludePathPatterns").invoke(interceptor);
        } catch (NoSuchMethodException exception) {
            return (String[]) MappedInterceptor.class.getMethod("getPathPatterns").invoke(interceptor);
        }
    }

    /**
     * 测试结束后执行 <code>ThreadContext.clear()</code>、<code>RequestContextHolder.resetRequestAttributes()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void clearContext() {
        ThreadContext.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * 验证<code>registry.entries().size()</code> 等于 <code>2</code>，<code>mapped.getInterceptor()</code> 与…为同一实例 <code>interceptor</code>。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void nonEmptyInterceptorsAreRegisteredWithTheirPaths() throws Exception {
        BaseWebInterceptor interceptor = new BaseWebInterceptor() {
            /**
             * 获取值。
             * @return 结果数值。
             */
            @Override
            public int getOrder() {
                return 0;
            }

            /**
             * pathPatterns() 方法。
             * @return 结果字符串。
             */
            @Override
            public String[] pathPatterns() {
                return new String[]{"/protected/**"};
            }

            /**
             * excludePathPatterns() 方法。
             * @return 结果字符串。
             */
            @Override
            public String[] excludePathPatterns() {
                return new String[]{"/protected/skipped"};
            }
        };
        BaseWebInterceptor second = new BaseWebInterceptor() {
            /**
             * 获取值。
             * @return 结果数值。
             */
            @Override
            public int getOrder() {
                return 1;
            }
        };
        BaseWebConfig config = new BaseWebConfig(java.util.Arrays.asList(interceptor, second),
                new BaseCoreProperties(), Collections.emptyList());
        RecordingRegistry registry = new RecordingRegistry();
        config.addInterceptors(registry);
        assertEquals(2, registry.entries().size(), "all non-empty interceptors must be registered");
        MappedInterceptor mapped = (MappedInterceptor) registry.entries().get(0);
        assertSame(interceptor, mapped.getInterceptor());
        assertArrayEquals(new String[]{"/protected/**"}, includedPatterns(mapped));
        assertSame(second, ((MappedInterceptor) registry.entries().get(1)).getInterceptor());
        MockHttpServletRequest included = new MockHttpServletRequest("GET", "/protected/ok");
        ServletRequestPathUtils.parseAndCache(included);
        assertTrue(mapped.matches(included));
        MockHttpServletRequest excluded = new MockHttpServletRequest("GET", "/protected/skipped");
        ServletRequestPathUtils.parseAndCache(excluded);
        assertFalse(mapped.matches(excluded));
    }

    /**
     * 验证<code>registry.entries().isEmpty()</code>为真。
     */
    @Test
    void emptyAndNullInterceptorListsAreSafe() {
        RecordingRegistry registry = new RecordingRegistry();
        new BaseWebConfig(Collections.emptyList(), new BaseCoreProperties(), Collections.emptyList()).addInterceptors(registry);
        new BaseWebConfig(null, new BaseCoreProperties(), Collections.emptyList()).addInterceptors(registry);
        assertTrue(registry.entries().isEmpty());
    }

    /**
     * 验证<code>template.headers().get(name)</code>非空。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void systemIdDefaultsForNullAndEmptyButPreservesAValue() throws Exception {
        for (String value : new String[]{null, "", "tenant-system"}) {
            ThreadContext.clear();
            if (Objects.nonNull(value)) {
                ThreadContext.put(SYSTEM_ID, value);
            }
            RequestTemplate template = new RequestTemplate();
            template.methodMetadata(new Contract.Default().parseAndValidateMetadata(HeaderClient.class).get(0));
            template.feignTarget(new Target.HardCodedTarget<HeaderClient>(HeaderClient.class, "parity", "http://localhost"));
            new FeignHeaderInterceptor().apply(template);
            String expected = Objects.isNull(value) || value.isEmpty() ? "0" : "tenant-system";
            for (String name : FeignHeaderInterceptor.HEADER_SYSTEM_IDS) {
                assertNotNull(template.headers().get(name), name + " must be present");
                assertEquals(Collections.singletonList(expected), new java.util.ArrayList<String>(template.headers().get(name)), name);
            }
        }
    }

    /**
     * 验证<code>response.getCode()</code> 等于 <code>400</code>，<code>response.getMsg()</code> 等于 <code>enabled ? "localized header message" : "缺少请求头: [X-Parity]."</code>。
     *
     * @throws Exception 反射访问被测成员时失败
     */
    @Test
    void missingHeaderResponsePreservesStatusAndMessageWithOrWithoutI18n() throws Exception {
        GlobalExceptionHandler handler = new GlobalExceptionHandler() {
            /**
             * logException() 方法。
             * @param exception exception 参数。
             */
            @Override
            protected void logException(Exception exception) {
            }

            /**
             * 获取值。
             * @param ex 异常对象。
             * @param key 幂等键。
             * @param fallback 字符串参数。
             * @return 结果字符串。
             */
            @Override
            protected String getLocaleMessage(Exception ex, String key, String fallback) {
                return "localized header message";
            }
        };
        ServerI18nProperties properties = new ServerI18nProperties();
        ReflectionTestUtils.setField(handler, "serverI18NProperties", properties);
        MissingRequestHeaderException exception = new MissingRequestHeaderException("X-Parity",
                new MethodParameter(ThreeLineWebParityTest.class.getDeclaredMethod("headerEndpoint", String.class), 0));
        for (boolean enabled : new boolean[]{false, true}) {
            properties.setEnabled(enabled);
            R<String> response = handler.missingRequestHeaderException(exception);
            assertEquals(400, response.getCode());
            assertEquals(enabled ? "localized header message" : "缺少请求头: [X-Parity].", response.getMsg());
        }
    }

    /**
     * 作为空实现的测试替身，调用时保持当前夹具状态。
     *
     * @param value 当前用例传入的值
     */
    private void headerEndpoint(String value) {
    }

    /**
     * 提供 <code>request()</code> 等供当前测试使用的独立操作。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface HeaderClient {
        /**
         * 向合同测试服务根路径发出不自动透传请求头和租户标识的 Feign GET 请求。
         */
        @RequestLine("GET /")
        @FeignHeader(autoFillTenantId = false, useWebRequestHeader = false)
        void request();
    }

    /**
     * 实现 <code>InterceptorRegistry</code>，供测试调用 <code>entries()</code> 并观察结果。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static class RecordingRegistry extends InterceptorRegistry {
        /**
         * 通过 <code>getInterceptors()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>getInterceptors()</code>
         */
        List<Object> entries() {
            return getInterceptors();
        }
    }
}
