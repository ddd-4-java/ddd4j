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

import java.util.Objects;
import io.ddd4j.core.util.I18nKit;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.cache.CacheKit;
import io.ddd4j.core.api.R;
import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.web.core.context.WebRequestContext;
import io.ddd4j.web.core.error.WebStatusException;
import io.ddd4j.web.testkit.AbstractWebContractTest;
import io.ddd4j.web.testkit.WebContractClient;
import io.ddd4j.web.testkit.WebContractPaths;
import io.ddd4j.web.testkit.WebContractResponse;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Post;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 通过 <code>contractClient.request()</code>、<code>response.status()</code>、<code>response.body()</code> 验证 <code>Ddd4jMicronautWebContract</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jMicronautWebContractTest extends AbstractWebContractTest {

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
     * 当前测试启动并负责释放的本地服务。
     */
    private EmbeddedServer server;
    /**
     * 执行真实请求供公共 HTTP 合同断言使用的客户端。
     */
    private WebContractClient contractClient;

    /**
     * 测试执行前执行 <code>CacheKit.build()</code>、<code>mock()</code>、<code>ApplicationContext.run()</code>、<code>BaseContext.inject()</code> 完成资源准备。
     */
    @BeforeEach
    void setUp() {
        CacheKit.build("micronaut-contract", 300L);
        Subject subject = mock(Subject.class);
        when(subject.verify("contract-valid-token")).thenReturn(new AuthPrincipal().setUserId("contract-user"));

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("micronaut.server.port", -1);
        properties.put("ddd4j.web.public-paths", Arrays.asList(
                WebContractPaths.SUCCESS,
                WebContractPaths.CREATED,
                WebContractPaths.PUBLIC,
                WebContractPaths.CONTEXT,
                WebContractPaths.IDEMPOTENT,
                "/contract/async-context",
                "/contract/errors/**"));
        properties.put("ddd4j.web.idempotency-cache-name", "micronaut-contract");
        server = ApplicationContext.run(EmbeddedServer.class, properties);
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider(subject));
        contractClient = new MicronautContractClient(server.getPort());
    }

    /**
     * 测试结束后执行 <code>server.close()</code>、<code>ThreadContext.clear()</code>、<code>BaseContext.clear()</code>、<code>CacheKit.unregister()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void tearDown() {
        if (Objects.nonNull(server)) {
            server.close();
        }
        ThreadContext.clear();
        BaseContext.clear();
        CacheKit.unregister("micronaut-contract");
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
     * 验证<code>response.status()</code> 等于 <code>200</code>，<code>response.body().contains("tenant-async")</code>为真。
     */
    @Test
    void shouldPropagateTenantAcrossReactorScheduler() {
        WebContractResponse response = contractClient.request("GET", "/contract/async-context",
                Collections.singletonMap("X-Tenant-Id", "tenant-async"), null);

        assertEquals(200, response.status(), response.body());
        assertTrue(response.body().contains("tenant-async"));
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
    private static final class MicronautContractClient implements WebContractClient {
        /**
         * 当前夹具服务绑定的本地端口。
         */
        private final int port;

        /**
         * 初始化 <code>MicronautContractClient</code> 使用的 <code>port</code>。
         *
         * @param port <code>port</code> 字段
         */
        MicronautContractClient(int port) {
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
                    conn.setRequestProperty("Content-Type", "application/json");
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
                throw new IllegalStateException("Micronaut contract request failed", exception);
            }
        }
    }
}

/**
 * 由应用框架注册、供测试发起真实请求的控制器。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Controller("/contract")
final class MicronautContractController {

    /**
     * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "ok"))</code>
     */
    @Get("/success")
    R<Map<String, String>> success() {
        return R.ok(Collections.singletonMap("result", "ok"));
    }

    /**
     * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "ok"))</code>
     */
    @Get("/public")
    R<Map<String, String>> publicEndpoint() {
        return R.ok(Collections.singletonMap("result", "ok"));
    }

    /**
     * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "ok"))</code>
     */
    @Get("/protected")
    R<Map<String, String>> protectedEndpoint() {
        return R.ok(Collections.singletonMap("result", "ok"));
    }

    /**
     * 通过 <code>HttpResponse.created()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>HttpResponse.created(R.ok(Map.of("result", "created")))</code>
     */
    @Post("/created")
    HttpResponse<R<Map<String, String>>> created() {
        return HttpResponse.created(R.ok(Collections.singletonMap("result", "created")));
    }

    /**
     * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>R.ok(data)</code>
     */
    @Get("/context")
    R<Map<String, Object>> context() {
        WebRequestContext requestContext = Ddd4jMicronautContext.current()
                .orElseThrow(() -> new IllegalStateException("Micronaut request context is missing"))
                .requestContext();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("requestId", requestContext.requestId());
        data.put("traceId", requestContext.traceId());
        data.put("tenantId", requestContext.tenantId());
        data.put("message", I18nKit.get("ddd4j.test.localized-order"));
        return R.ok(data);
    }

    /**
     * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "accepted"))</code>
     */
    @Post("/idempotent")
    R<Map<String, String>> idempotent() {
        return R.ok(Collections.singletonMap("result", "accepted"));
    }

    /**
     * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("tenantId", tenantId))</code>
     */
    @Get("/async-context")
    Mono<R<Map<String, Object>>> asyncContext() {
        return Mono.delay(Duration.ofMillis(10)).publishOn(Schedulers.boundedElastic()).map(ignored -> {
            String tenantId = ThreadContext.get(ContextConstants.TENANT_ID);
            if (Objects.isNull(tenantId)) {
                throw new IllegalStateException("Micronaut async tenant context is missing");
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("tenantId", tenantId);
            return R.ok(data);
        });
    }

    /**
     * 构造 <code>IllegalStateException</code>、<code>IllegalArgumentException</code> 作为当前测试的输入或结果。
     *
     * @param type 用来解析、检查或构造测试对象的 Java 类型
     * @return 该异常路径没有正常返回结果
     */
    @Get("/errors/{type}")
    R<Void> error(String type) {
        RuntimeException ex;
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
    }
}
