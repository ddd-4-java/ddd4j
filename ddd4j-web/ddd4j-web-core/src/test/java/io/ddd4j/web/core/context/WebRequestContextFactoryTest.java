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
package io.ddd4j.web.core.context;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 类型说明。
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 1.0.x
 */
class WebRequestContextFactoryTest {

    /** 跳过通配符和被拒绝的语言，按权重选择首个具体语言。 */
    @Test
    void selectsPreferredConcreteLanguage() {
        assertEquals(Locale.GERMANY, WebRequestContextFactory.preferredLocale(
                "en-US;q=0.2, *;q=1, de-DE;q=0.9, fr;q=0"));
    }

    /** 缺失、无效或没有可接受具体语言的请求均沿用应用默认语言。 */
    @Test
    void fallsBackWhenNoConcreteLanguageIsAcceptable() {
        Locale fallback = Locale.getDefault();
        assertEquals(fallback, WebRequestContextFactory.preferredLocale(null));
        assertEquals(fallback, WebRequestContextFactory.preferredLocale("  "));
        assertEquals(fallback, WebRequestContextFactory.preferredLocale("de;q=bad"));
        assertEquals(fallback, WebRequestContextFactory.preferredLocale("*, fr;q=0"));
    }


    /** \u53ef\u91cd\u590d\u67e5\u627e\u540c\u4e00\u6d4b\u8bd5\u8bb0\u5f55\u7684\u56fa\u5b9a\u6807\u8bc6\u3002 */
    private static final RequestIdGenerator FIXED_ID = () -> "generated-request";

    /**
     * \u521b\u5efa <code>new WebRequestData</code> \u4f9b\u5f53\u524d\u6d4b\u8bd5\u8def\u5f84\u8c03\u7528\u3002
     * @param requestId \u7528\u4e8e\u68c0\u67e5\u8bf7\u6c42\u5934\u53ca\u54cd\u5e94\u5bf9\u5e94\u5173\u7cfb\u7684\u6807\u8bc6
     * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>new WebRequestData(requestId, "t-1", "tenant-a", "Bearer x", Locale.CHINA, "1.2.3.4", null, "10.0.0.1", "GET", "/api")</code>
     */
    private static WebRequestData requestData(String requestId) {
        return new WebRequestData(requestId, "t-1", "tenant-a", "Bearer x", Locale.CHINA,
                "1.2.3.4", null, "10.0.0.1", "GET", "/api");
    }

    /** \u9a8c\u8bc1<code>context.requestId()</code> \u7b49\u4e8e <code>"provided-id"</code>\uff0c<code>context.clientIp()</code> \u7b49\u4e8e <code>"10.0.0.1"</code>\u3002 */
    @Test
    void createUsesRequestIdWhenProvided() {
        WebRequestContextFactory factory = new WebRequestContextFactory(FIXED_ID,
                (f, r, a) -> "10.0.0.1");
        WebRequestContext context = factory.create(requestData("provided-id"));

        assertEquals("provided-id", context.requestId());
        assertEquals("10.0.0.1", context.clientIp());
    }

    /** \u9a8c\u8bc1<code>context.requestId()</code> \u7b49\u4e8e <code>"generated-request"</code>\u3002 */
    @Test
    void createGeneratesRequestIdWhenBlank() {
        WebRequestContextFactory factory = new WebRequestContextFactory(FIXED_ID,
                (f, r, a) -> null);
        WebRequestContext context = factory.create(requestData("  "));

        assertEquals("generated-request", context.requestId());
    }

    /** \u9a8c\u8bc1<code>factory.create(requestData(null))</code> \u629b\u51fa <code>IllegalStateException.class</code>\u3002 */
    @Test
    void createRejectsBlankGeneratedRequestId() {
        WebRequestContextFactory factory = new WebRequestContextFactory(() -> "  ",
                (f, r, a) -> null);
        assertThrows(IllegalStateException.class, () -> factory.create(requestData(null)));
    }

    /** \u9a8c\u8bc1<code>factory.create(null)</code> \u629b\u51fa <code>NullPointerException.class</code>\u3002 */
    @Test
    void createRejectsNullData() {
        WebRequestContextFactory factory = new WebRequestContextFactory(FIXED_ID, (f, r, a) -> null);
        assertThrows(NullPointerException.class, () -> factory.create(null));
    }

    /** \u9a8c\u8bc1<code>context.requestId().trim().isEmpty()</code>\u4e3a\u5047\u3002 */
    @Test
    void defaultFactoryUsesDefaults() {
        WebRequestContextFactory factory = new WebRequestContextFactory();
        WebRequestContext context = factory.create(requestData(null));
        org.junit.jupiter.api.Assertions.assertFalse(context.requestId().trim().isEmpty());
    }
}
