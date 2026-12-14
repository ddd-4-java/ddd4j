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
package io.ddd4j.web.helidon;

import io.ddd4j.core.util.I18nKit;
import org.junit.jupiter.api.Test;
import io.ddd4j.cache.CacheKit;
import io.ddd4j.core.api.R;
import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.web.core.context.WebContextScope;
import io.ddd4j.web.core.error.WebStatusException;
import io.ddd4j.web.testkit.AbstractWebContractTest;
import io.ddd4j.web.testkit.WebContractClient;
import io.ddd4j.web.testkit.WebContractPaths;
import io.ddd4j.web.testkit.WebContractResponse;
import io.helidon.microprofile.server.Server;
import javax.ws.rs.ApplicationPath;
import javax.ws.rs.Consumes;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Invocation;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.Application;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** \u5b9e\u73b0 <code>AbstractWebContractTest</code>\uff0c\u4f9b\u6d4b\u8bd5\u8c03\u7528 <code>setUp()</code>\u3001<code>tearDown()</code>\u3001<code>client()</code> \u5e76\u89c2\u5bdf\u7ed3\u679c\u3002 */
class Ddd4jHelidonWebContractTest extends AbstractWebContractTest {

    /** 验证请求的首选应答语言进入领域消息解析。 */
    @Test
    void resolvesPreferredRequestLanguage() throws Exception {
        assertRequestLanguage();
    }


    /**
     * 执行真实请求供公共 HTTP 合同断言使用的客户端。
     */
    private final WebContractClient contractClient = new HelidonContractClient();
    /** 保存 <code>server</code> 对应的 <code>Server</code> 数据。 */
    private static Server server;
    /** 保存 <code>http Client</code> 对应的 <code>Client</code> 数据。 */
    private static Client httpClient;
    /** \u5f53\u524d\u6620\u5c04\u3001\u4ee3\u7406\u6216\u53cd\u5c04\u8c03\u7528\u9700\u8981\u66f4\u65b0\u7684\u76ee\u6807\u5bf9\u8c61\u3002 */
    private static WebTarget target;

    /** 初始化测试资源，调用 <code>System.setProperty</code>、<code>Server.builder</code>、<code>ClientBuilder.newClient</code>。 */
    @BeforeAll
    static void startServer() {
        System.setProperty("ddd4j.web.public-paths", "/contract/success,/contract/public,/contract/created,"
                + "/contract/context,/contract/idempotent,/contract/errors/**");
        System.setProperty("ddd4j.web.idempotency.cache-name", "helidon-contract");
        server = Server.builder().host("127.0.0.1").port(0)
                .addApplication(new ContractApplication()).build().start();
        httpClient = ClientBuilder.newClient();
        target = httpClient.target("http://127.0.0.1:" + server.port());
    }

    /** 释放测试资源，调用 <code>httpClient.close</code>、<code>server.stop</code>、<code>System.clearProperty</code>。 */
    @AfterAll
    static void stopServer() {
        if (Objects.nonNull(httpClient)) {
            httpClient.close();
        }
        if (Objects.nonNull(server)) {
            server.stop();
        }
        System.clearProperty("ddd4j.web.public-paths");
        System.clearProperty("ddd4j.web.idempotency.cache-name");
    }

    /** \u6d4b\u8bd5\u6267\u884c\u524d\u6267\u884c <code>CacheKit.build()</code>\u3001<code>mock()</code>\u3001<code>BaseContext.inject()</code>\u3001<code>provider()</code> \u5b8c\u6210\u8d44\u6e90\u51c6\u5907\u3002 */
    @BeforeEach
    void setUp() {
        CacheKit.build("helidon-contract", 300L);
        Subject subject = mock(Subject.class);
        when(subject.verify("contract-valid-token")).thenReturn(new AuthPrincipal().setUserId("contract-user"));
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider(subject));
    }

    /** \u6d4b\u8bd5\u7ed3\u675f\u540e\u6267\u884c <code>ThreadContext.clear()</code>\u3001<code>BaseContext.clear()</code>\u3001<code>CacheKit.unregister()</code> \u5b8c\u6210\u8d44\u6e90\u56de\u6536\u6216\u72b6\u6001\u6062\u590d\u3002 */
    @AfterEach
    void tearDown() {
        ThreadContext.clear();
        BaseContext.clear();
        CacheKit.unregister("helidon-contract");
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
     * \u521b\u5efa <code>new SubjectProvider</code> \u4f9b\u5f53\u524d\u6d4b\u8bd5\u8def\u5f84\u8c03\u7528\u3002
     * @param subject \u7528\u4e8e\u6784\u9020\u672c\u6b21\u8fd4\u56de\u7ed3\u679c\u7684 <code>Subject</code> \u8f93\u5165
     * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>new SubjectProvider(){ &#64;Override public Subject getSubject() { return subject; } }</code>
     */
    private SubjectProvider provider(Subject subject) {
        return new SubjectProvider() {
            @Override
            public Subject getSubject() {
                return subject;
            }
        };
    }

    /** \u5c06\u6d4b\u8bd5\u8d44\u6e90\u6ce8\u518c\u5230\u5b9e\u9645\u8fd0\u884c\u5bb9\u5668\u7684\u5e94\u7528\u5165\u53e3\u3002 */
    @ApplicationPath("/")
    public static class ContractApplication extends Application {

        /**
         * \u63d0\u4f9b Helidon HTTP \u5408\u540c\u6240\u9700\u7684\u793a\u4f8b\u8d44\u6e90\u53ca\u6807\u51c6\u8bf7\u6c42\u8fc7\u6ee4\u5668\u3002
         * @return \u7531 Helidon \u521b\u5efa\u5e76\u6ce8\u518c\u7684\u5408\u540c\u7ec4\u4ef6\u7c7b\u578b\u96c6\u5408
         */
        @Override
        public Set<Class<?>> getClasses() {
            return new HashSet<>(Arrays.<Class<?>>asList(ContractResource.class,
                    Ddd4jHelidonRequestFilter.class,
                    Ddd4jHelidonResponseFilter.class,
                    Ddd4jHelidonExceptionMapper.class,
                    Ddd4jHelidonIllegalStateExceptionMapper.class));
        }
    }

    /** \u5411\u6d4b\u8bd5\u5bb9\u5668\u6ce8\u518c <code>success()</code>\u3001<code>publicEndpoint()</code>\u3001<code>protectedEndpoint()</code>\u3001<code>created()</code> \u7b49\u6d4b\u8bd5\u5165\u53e3\u6216\u7ec4\u4ef6\u3002 */
    @Path("/contract")
    @Produces(MediaType.APPLICATION_JSON)
    public static final class ContractResource {

        /**
         * \u901a\u8fc7 <code>R.ok()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
         * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>R.ok(Map.of("result", "ok"))</code>
         */
        @GET
        @Path("/success")
        public R<Map<String, String>> success() {
            return R.ok(Collections.singletonMap("result", "ok"));
        }

        /**
         * \u901a\u8fc7 <code>R.ok()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
         * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>R.ok(Map.of("result", "ok"))</code>
         */
        @GET
        @Path("/public")
        public R<Map<String, String>> publicEndpoint() {
            return R.ok(Collections.singletonMap("result", "ok"));
        }

        /**
         * \u901a\u8fc7 <code>R.ok()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
         * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>R.ok(Map.of("result", "ok"))</code>
         */
        @GET
        @Path("/protected")
        public R<Map<String, String>> protectedEndpoint() {
            return R.ok(Collections.singletonMap("result", "ok"));
        }

        /**
         * \u901a\u8fc7 <code>Response.status()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
         * @param ignoredBody \u672c\u6b21\u8c03\u7528\u4f7f\u7528\u7684 <code>String</code> \u53c2\u6570 <code>ignoredBody</code>
         * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>Response.status(Response.Status.CREATED).entity(R.ok(Map.of("result", "created"))).build()</code>
         */
        @POST
        @Path("/created")
        @Consumes(MediaType.APPLICATION_JSON)
        public Response created(String ignoredBody) {
            return Response.status(Response.Status.CREATED)
                    .entity(R.ok(Collections.singletonMap("result", "created"))).build();
        }

        /**
         * \u901a\u8fc7 <code>R.ok()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
         * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>R.ok(data)</code>
         */
        @GET
        @Path("/context")
        public R<Map<String, Object>> context() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("requestId", ThreadContext.get(WebContextScope.REQUEST_ID));
            data.put("traceId", ThreadContext.get(WebContextScope.TRACE_ID));
            data.put("tenantId", ThreadContext.get(ContextConstants.TENANT_ID));
            data.put("message", I18nKit.get("ddd4j.test.localized-order"));
            return R.ok(data);
        }

        /**
         * \u901a\u8fc7 <code>R.ok()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
         * @param ignoredBody \u672c\u6b21\u8c03\u7528\u4f7f\u7528\u7684 <code>String</code> \u53c2\u6570 <code>ignoredBody</code>
         * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>R.ok(Map.of("result", "accepted"))</code>
         */
        @POST
        @Path("/idempotent")
        @Consumes(MediaType.APPLICATION_JSON)
        public R<Map<String, String>> idempotent(String ignoredBody) {
            return R.ok(Collections.singletonMap("result", "accepted"));
        }

        /**
         * \u6784\u9020 <code>IllegalArgumentException</code>\u3001<code>SecurityException</code> \u4f5c\u4e3a\u5f53\u524d\u6d4b\u8bd5\u7684\u8f93\u5165\u6216\u7ed3\u679c\u3002
         * @param type \u7528\u6765\u89e3\u6790\u3001\u68c0\u67e5\u6216\u6784\u9020\u6d4b\u8bd5\u5bf9\u8c61\u7684 Java \u7c7b\u578b
         * @return \u63d0\u4f9b\u7ed9\u540e\u7eed\u5951\u7ea6\u65ad\u8a00\u7684 <code>R&lt;Void&gt;</code> \u7ed3\u679c
         */
        @GET
        @Path("/errors/{type}")
        public R<Void> error(@PathParam("type") String type) {
            switch (type) {
                case "bad-request": throw new IllegalArgumentException("bad request");
                case "forbidden": throw new SecurityException("forbidden");
                case "not-found": throw new NoSuchElementException("not found");
                case "conflict": throw new IllegalStateException("conflict");
                case "unsupported-media-type": throw new WebStatusException(415, "unsupported media type");
                case "unprocessable-entity": throw new WebStatusException(422, "unprocessable entity");
                case "too-many-requests": throw new WebStatusException(429, "too many requests");
                default: throw new RuntimeException("internal failure");
            }
        }
    }

    /** \u5728\u5f53\u524d HTTP \u6846\u67b6\u4e2d\u6267\u884c\u5171\u7528\u5408\u540c\u7684\u5ba2\u6237\u7aef\u9002\u914d\u5668\u3002 */
    private final class HelidonContractClient implements WebContractClient {

        /**
         * 通过当前客户端发起 HTTP 请求。
         *
         * @param method HTTP 方法
         * @param path 请求路径
         * @param headers 请求头
         * @param body 请求体
         * @return 响应快照
         */
        @Override
        public WebContractResponse request(String method, String path, Map<String, String> headers, String body) {
            Invocation.Builder builder = target.path(path).request();
            headers.forEach(builder::header);
            Response response = Objects.isNull(body)
                    ? builder.method(method)
                    : builder.method(method, Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));
            try (Response closeable = response) {
                Map<String, List<String>> responseHeaders = new LinkedHashMap<>();
                response.getStringHeaders().forEach((name, values) -> responseHeaders.put(name, new ArrayList<>(values)));
                return new WebContractResponse(response.getStatus(), responseHeaders, response.readEntity(String.class));
            }
        }
    }
}
