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
package io.ddd4j.web.javalin;

import java.util.Objects;
import io.ddd4j.core.util.I18nKit;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.cache.CacheKit;
import io.ddd4j.core.api.R;
import io.ddd4j.core.health.ReadinessResult;
import io.ddd4j.core.health.RuntimeReadinessRegistry;
import io.ddd4j.web.core.health.ReadinessEndpoint;
import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.web.core.auth.BearerSubjectAuthenticator;
import io.ddd4j.web.core.auth.WebAccessPolicy;
import io.ddd4j.web.core.context.WebContextScope;
import io.ddd4j.web.core.context.WebRequestContextFactory;
import io.ddd4j.web.core.context.WebRequestLifecycle;
import io.ddd4j.web.core.error.DefaultWebExceptionTranslator;
import io.ddd4j.web.core.error.WebStatusException;
import io.ddd4j.web.core.idempotency.CacheIdempotencyGuard;
import io.ddd4j.web.core.idempotency.WebIdempotencyLifecycle;
import io.ddd4j.web.testkit.AbstractWebContractTest;
import io.ddd4j.web.testkit.WebContractClient;
import io.ddd4j.web.testkit.WebContractPaths;
import io.ddd4j.web.testkit.WebContractResponse;
import io.javalin.Javalin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 验证 <code>Ddd4jJavalinWeb</code> 在<code>readinessEndpointReflectsRegistry</code>等操作中的行为契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jJavalinWebContractTest extends AbstractWebContractTest {

    /**
     * 验证请求的首选应答语言进入领域消息解析。
     *
     * @throws Exception 发送语言协商请求或读取响应失败时
     */
    @Test
    void resolvesPreferredRequestLanguage() throws Exception {
        assertRequestLanguage();
    }


    /**
     * 由当前测试启动和关闭的应用实例。
     */
    private Javalin app;
    /**
     * 执行真实请求供公共 HTTP 合同断言使用的客户端。
     */
    private WebContractClient contractClient;
    /**
     * 汇总当前组件就绪状态的注册表。
     */
    private RuntimeReadinessRegistry readinessRegistry;

    /**
     * 测试执行前执行 <code>CacheKit.build()</code>、<code>mock()</code>、<code>BaseContext.inject()</code>、<code>provider()</code> 完成资源准备。
     */
    @BeforeEach
    void setUp() {
        CacheKit.build("javalin-contract", 300L);
        Subject subject = mock(Subject.class);
        when(subject.verify("contract-valid-token")).thenReturn(new AuthPrincipal().setUserId("contract-user"));
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider(subject));

        WebRequestLifecycle requestLifecycle = new WebRequestLifecycle(new BearerSubjectAuthenticator(),
                WebAccessPolicy.requiredExcept(path -> !WebContractPaths.PROTECTED.equals(path)));
        readinessRegistry = new RuntimeReadinessRegistry();
        Ddd4jJavalinWeb ddd4jWeb = new Ddd4jJavalinWeb(new WebRequestContextFactory(), requestLifecycle,
                new DefaultWebExceptionTranslator(),
                new WebIdempotencyLifecycle(new CacheIdempotencyGuard("javalin-contract")), readinessRegistry);
        app = Javalin.create(config -> {
            config.showJavalinBanner = false;
            config.contextResolvers(resolvers -> resolvers.ip = ignored -> "192.0.2.41");
        });
        app.get("/audit-peer", context -> context.result(ThreadContext.<String>get(WebContextScope.CLIENT_IP)));
        ddd4jWeb.configure(app);
        registerContractRoutes(app);
        app.start(0);
        contractClient = new JavalinContractClient(app.port());
    }

    /** 实际连接的对端地址应独立于框架自定义的代理 IP。 */
    @Test
    void auditUsesServletPeerAddress() {
        WebContractResponse response = client().request("GET", "/audit-peer", Collections.emptyMap(), null);
        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("127.0.0.1");
    }

    /**
     * 测试结束后执行 <code>app.stop()</code>、<code>ThreadContext.clear()</code>、<code>BaseContext.clear()</code>、<code>CacheKit.unregister()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void tearDown() {
        if (Objects.nonNull(app)) {
            app.stop();
        }
        ThreadContext.clear();
        BaseContext.clear();
        CacheKit.unregister("javalin-contract");
    }

    /**
     * 返回发送测试请求所用的客户端。
     *
     * @return 实际返回<code>contractClient</code>，供调用方取得当前值
     */
    @Override
    protected WebContractClient client() {
        return contractClient;
    }

    /**
     * 验证<code>ready.status()</code> 等于 <code>200</code>，<code>ready.body()</code> 包含 <code>"\"ready\":true"</code>，<code>unavailable.body()</code> 包含 <code>"\"ready\":false"</code>。
     */
    @Test
    void readinessEndpointReflectsRegistryWithoutLeakingDetails() {
        WebContractResponse ready = client().request("GET", ReadinessEndpoint.PATH, Collections.emptyMap(), null);
        assertThat(ready.status()).isEqualTo(200);
        assertThat(ready.body()).contains("\"ready\":true");

        readinessRegistry.register(() -> ReadinessResult.unavailable("database", "secret diagnostic"));
        WebContractResponse unavailable = client().request("GET", ReadinessEndpoint.PATH, Collections.emptyMap(), null);
        assertThat(unavailable.status()).isEqualTo(503);
        assertThat(unavailable.body()).contains("\"ready\":false")
                .doesNotContain("database", "secret diagnostic");
    }

    /**
     * 执行 <code>register Contract Routes</code>，调用 <code>javalinApp.get</code>、<code>context.json</code>、<code>R.ok</code>。
     *
     * @param javalinApp 传入此操作的 <code>Javalin</code> 类型 <code>javalinApp</code>
     */
    private void registerContractRoutes(Javalin javalinApp) {
        javalinApp.get(WebContractPaths.SUCCESS, context -> context.json(R.ok(Collections.singletonMap("result", "ok"))));
        javalinApp.get(WebContractPaths.PUBLIC, context -> context.json(R.ok(Collections.singletonMap("result", "ok"))));
        javalinApp.get(WebContractPaths.PROTECTED, context -> context.json(R.ok(Collections.singletonMap("result", "ok"))));
        javalinApp.post(WebContractPaths.CREATED, context -> context.status(201)
                .json(R.ok(Collections.singletonMap("result", "created"))));
        javalinApp.get(WebContractPaths.CONTEXT, context -> {
            Map<String, Object> requestContext = new LinkedHashMap<>();
            requestContext.put("requestId", ThreadContext.get(WebContextScope.REQUEST_ID));
            requestContext.put("traceId", ThreadContext.get(WebContextScope.TRACE_ID));
            requestContext.put("tenantId", ThreadContext.get(ContextConstants.TENANT_ID));
            requestContext.put("message", I18nKit.get("ddd4j.test.localized-order"));
            context.json(R.ok(requestContext));
        });
        javalinApp.post(WebContractPaths.IDEMPOTENT,
                context -> context.json(R.ok(Collections.singletonMap("result", "accepted"))));
        javalinApp.get("/contract/errors/{type}", context -> {
            String type = context.pathParam("type");
            Exception ex;
            switch (type) {
                case "bad-request":
                    ex = new IllegalArgumentException("bad request");
                    break;
                case "forbidden":
                    ex = new SecurityException("forbidden");
                    break;
                case "not-found":
                    ex = new NoSuchElementException("not found");
                    break;
                case "conflict":
                    ex = new IllegalStateException("conflict");
                    break;
                case "unsupported-media-type":
                    ex = new WebStatusException(415, "unsupported media type");
                    break;
                case "unprocessable-entity":
                    ex = new WebStatusException(422, "unprocessable entity");
                    break;
                case "too-many-requests":
                    ex = new WebStatusException(429, "too many requests");
                    break;
                default:
                    ex = new RuntimeException("internal failure");
                    break;
            }
            throw ex;
        });
    }

    /**
     * 创建 <code>new SubjectProvider</code> 供当前测试路径调用。
     *
     * @param subject 用于构造本次返回结果的 <code>Subject</code> 输入
     * @return 当前测试使用的结果，取自 <code>new SubjectProvider(){ @Override public Subject getSubject() { return subject; } }</code>
     */
    private SubjectProvider provider(Subject subject) {
        return new SubjectProvider() {
            @Override
            public Subject getSubject() {
                return subject;
            }
        };
    }

    /**
     * 在当前 HTTP 框架中执行共用合同的客户端适配器。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class JavalinContractClient implements WebContractClient {
        /**
         * 当前夹具服务绑定的本地端口。
         */
        private final int port;

        /**
         * 初始化 <code>JavalinContractClient</code> 使用的 <code>port</code>。
         *
         * @param port <code>port</code> 字段
         */
        JavalinContractClient(int port) {
            this.port = port;
        }

        /**
         * 通过当前客户端发起 HTTP 请求。
         *
         * @param method  HTTP 方法
         * @param path    请求路径
         * @param headers 请求头
         * @param body    请求体
         * @return 响应快照
         */
        @Override
        public WebContractResponse request(String method, String path, Map<String, String> headers, String body) {
            try {
                URL url = new URL("http://127.0.0.1:" + port + path);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod(method);
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    conn.setRequestProperty(entry.getKey(), entry.getValue());
                }
                if (Objects.nonNull(body)) {
                    conn.setDoOutput(true);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(body.getBytes(StandardCharsets.UTF_8));
                    }
                }
                int statusCode = conn.getResponseCode();
                Map<String, java.util.List<String>> responseHeaders = new LinkedHashMap<>();
                for (Map.Entry<String, java.util.List<String>> entry : conn.getHeaderFields().entrySet()) {
                    if (Objects.nonNull(entry.getKey())) {
                        responseHeaders.put(entry.getKey(), entry.getValue());
                    }
                }
                String responseBody;
                InputStream responseStream = statusCode >= 400 ? conn.getErrorStream() : conn.getInputStream();
                if (Objects.isNull(responseStream)) {
                    responseBody = "";
                } else {
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(responseStream, StandardCharsets.UTF_8))) {
                        responseBody = reader.lines().collect(Collectors.joining("\n"));
                    }
                }
                conn.disconnect();
                return new WebContractResponse(statusCode, responseHeaders, responseBody);
            } catch (Exception exception) {
                throw new IllegalStateException("Javalin contract request failed", exception);
            }
        }
    }
}
