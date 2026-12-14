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

import io.ddd4j.web.core.auth.AuthenticationMode;
import io.ddd4j.web.core.auth.WebAccessPolicy;
import io.ddd4j.web.core.context.WebRequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 通过 <code>mock()</code>、<code>environment.getProperty()</code>、<code>eq()</code> 验证 <code>PublicPathPolicyContract</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class PublicPathPolicyContractTest {

    /**
     * 创建 <code>new WebRequestContext</code> 供当前测试路径调用。
     *
     * @param path 测试请求的资源路径或待访问文件路径
     * @return 当前测试使用的结果，取自 <code>new WebRequestContext("request", "trace", null, null, Locale.ROOT, null, "GET", path)</code>
     */
    private static WebRequestContext request(String path) {
        return new WebRequestContext("request", "trace", null, null, Locale.ROOT, null, "GET", path);
    }

    /**
     * 验证<code>policy.authenticationMode(request("/health"))</code> 等于 <code>AuthenticationMode.DISABLED</code>，<code>policy.authenticationMode(request("/assets/file.js"))</code> 等于 <code>AuthenticationMode.DISABLED</code>，<code>policy.authenticationMode(request("/private"))</code> 等于 <code>AuthenticationMode.REQUIRED</code>。
     */
    @Test
    void nullAndBlankConfiguredPathsAreFilteredBeforeMatching() {
        Environment environment = mock(Environment.class);
        when(environment.getProperty(eq("ddd4j.web.public-paths"), eq(String[].class), any(String[].class)))
                .thenReturn(new String[]{null, " /health ", "", "/assets/**"});

        WebAccessPolicy policy = new DefaultWebFluxConfiguration().webAccessPolicy(environment);

        assertEquals(AuthenticationMode.DISABLED, policy.authenticationMode(request("/health")));
        assertEquals(AuthenticationMode.DISABLED, policy.authenticationMode(request("/assets/file.js")));
        assertEquals(AuthenticationMode.REQUIRED, policy.authenticationMode(request("/private")));
    }
}
