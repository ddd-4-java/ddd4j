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
package io.ddd4j.web.dropwizard;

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
import io.dropwizard.testing.junit5.ResourceExtension;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

import javax.ws.rs.*;
import javax.ws.rs.client.Entity;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import java.util.*;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 实现 <code>AbstractWebContractTest</code>，供测试调用 <code>setUp()</code>、<code>tearDown()</code>、<code>client()</code> 并观察结果。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jDropwizardWebContractTest extends AbstractWebContractTest {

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
     * 当前 HTTP 合同应用登记的请求过滤器。
     */
    private static final Ddd4jDropwizardRequestFilter REQUEST_FILTER = new Ddd4jDropwizardRequestFilter(
            new WebRequestContextFactory(),
            new WebRequestLifecycle(new BearerSubjectAuthenticator(),
                    WebAccessPolicy.requiredExcept(path -> !WebContractPaths.PROTECTED.equals(path))),
            new WebIdempotencyLifecycle(new CacheIdempotencyGuard("dropwizard-contract")));

    /**
     * 测试应用启动时注册的框架资源列表。
     */
    static final ResourceExtension RESOURCES = ResourceExtension.builder()
            .addResource(new ContractResource())
            .addProvider(REQUEST_FILTER)
            .addProvider(new Ddd4jDropwizardResponseFilter())
            .addProvider(new Ddd4jDropwizardExceptionMapper(new DefaultWebExceptionTranslator()))
            .addProvider(new Ddd4jDropwizardIllegalStateExceptionMapper())
            .build();

    /**
     * 执行真实请求供公共 HTTP 合同断言使用的客户端。
     */
    private final WebContractClient contractClient = new DropwizardContractClient();

    // Dropwizard 2 的扩展扫描依赖旧版 JUnit 内部反射 API，直接使用公开资源生命周期。
    /**
     * 初始化测试资源，调用 <code>RESOURCES.before</code>。
     *
     * @throws Throwable 完成 <code>start Resources</code> 操作失败
     */
    @BeforeAll
    static void startResources() throws Throwable {
        RESOURCES.before();
    }

    /**
     * 释放测试资源，调用 <code>RESOURCES.after</code>。
     *
     * @throws Throwable 完成 <code>stop Resources</code> 操作失败
     */
    @AfterAll
    static void stopResources() throws Throwable {
        RESOURCES.after();
    }

    /**
     * 测试执行前执行 <code>CacheKit.build()</code>、<code>mock()</code>、<code>BaseContext.inject()</code>、<code>provider()</code> 完成资源准备。
     */
    @BeforeEach
    void setUp() {
        CacheKit.build("dropwizard-contract", 300L);
        Subject subject = mock(Subject.class);
        when(subject.verify("contract-valid-token")).thenReturn(new AuthPrincipal().setUserId("contract-user"));
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider(subject));
    }

    /**
     * 测试结束后执行 <code>ThreadContext.clear()</code>、<code>BaseContext.clear()</code>、<code>CacheKit.unregister()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void tearDown() {
        ThreadContext.clear();
        BaseContext.clear();
        CacheKit.unregister("dropwizard-contract");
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
    private static final class DropwizardContractClient implements WebContractClient {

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
            javax.ws.rs.client.Invocation.Builder builder = RESOURCES.target(path).request();
            headers.forEach(builder::header);
            Response response = Objects.isNull(body)
                    ? builder.method(method)
                    : builder.method(method, Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));
            try {
                Map<String, List<String>> responseHeaders = new LinkedHashMap<>();
                response.getStringHeaders().forEach((name, values) -> responseHeaders.put(name, Collections.unmodifiableList(new java.util.ArrayList<>(values))));
                WebContractResponse contractResponse = new WebContractResponse(response.getStatus(), responseHeaders, response.readEntity(String.class));
                response.close();
                return contractResponse;
            } catch (Exception processingError) {
                throw new IllegalStateException("Dropwizard contract response processing failed", processingError);
            }
        }
    }

    /**
     * 向测试容器注册 <code>success()</code>、<code>publicEndpoint()</code>、<code>protectedEndpoint()</code>、<code>created()</code> 等测试入口或组件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Path("/contract")
    @Produces(MediaType.APPLICATION_JSON)
    public static final class ContractResource {

        /**
         * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "ok"))</code>
         */
        @GET
        @Path("/success")
        public R<Map<String, String>> success() {
            return R.ok(Collections.singletonMap("result", "ok"));
        }

        /**
         * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "ok"))</code>
         */
        @GET
        @Path("/public")
        public R<Map<String, String>> publicEndpoint() {
            return R.ok(Collections.singletonMap("result", "ok"));
        }

        /**
         * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "ok"))</code>
         */
        @GET
        @Path("/protected")
        public R<Map<String, String>> protectedEndpoint() {
            return R.ok(Collections.singletonMap("result", "ok"));
        }

        /**
         * 通过 <code>Response.status()</code> 取得当前测试需要的结果。
         *
         * @param ignoredBody 本次调用使用的 <code>String</code> 参数 <code>ignoredBody</code>
         * @return 当前测试使用的结果，取自 <code>Response.status(Response.Status.CREATED).entity(R.ok(Map.of("result", "created"))).build()</code>
         */
        @POST
        @Path("/created")
        @Consumes(MediaType.APPLICATION_JSON)
        public Response created(String ignoredBody) {
            return Response.status(Response.Status.CREATED)
                    .entity(R.ok(Collections.singletonMap("result", "created"))).build();
        }

        /**
         * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>R.ok(data)</code>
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
         * 通过 <code>R.ok()</code> 取得当前测试需要的结果。
         *
         * @param ignoredBody 本次调用使用的 <code>String</code> 参数 <code>ignoredBody</code>
         * @return 当前测试使用的结果，取自 <code>R.ok(Map.of("result", "accepted"))</code>
         */
        @POST
        @Path("/idempotent")
        @Consumes(MediaType.APPLICATION_JSON)
        public R<Map<String, String>> idempotent(String ignoredBody) {
            return R.ok(Collections.singletonMap("result", "accepted"));
        }

        /**
         * 构造 <code>IllegalArgumentException</code>、<code>SecurityException</code> 作为当前测试的输入或结果。
         *
         * @param type 用来解析、检查或构造测试对象的 Java 类型
         * @return 提供给后续契约断言的 <code>R&lt;Void&gt;</code> 结果
         */
        @GET
        @Path("/errors/{type}")
        public R<Void> error(@PathParam("type") String type) {
            RuntimeException __ex;
            switch (type) {
                case "bad-request":
                    __ex = new IllegalArgumentException("bad request");
                    break;
                case "forbidden":
                    __ex = new SecurityException("forbidden");
                    break;
                case "not-found":
                    __ex = new NoSuchElementException("not found");
                    break;
                case "conflict":
                    __ex = new IllegalStateException("conflict");
                    break;
                case "unsupported-media-type":
                    __ex = new WebStatusException(415, "unsupported media type");
                    break;
                case "unprocessable-entity":
                    __ex = new WebStatusException(422, "unprocessable entity");
                    break;
                case "too-many-requests":
                    __ex = new WebStatusException(429, "too many requests");
                    break;
                default:
                    __ex = new RuntimeException("internal failure");
                    break;
            }
            throw __ex;
        }
    }
}
